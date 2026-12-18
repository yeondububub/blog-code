package com.bank.system.common

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.redisson.api.RedissonClient
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.stereotype.Component
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@SpringBootTest
class IdempotencyConcurrencyTest @Autowired constructor(
    private val concurrencyTargetService: IdempotencyConcurrencyTargetService,
    private val redissonClient: RedissonClient
) {

    @Test
    @DisplayName("동일 Idempotency-Key로 동시 요청 100건이 들어와도 비즈니스 로직은 정확히 1회만 실행된다")
    fun concurrent100RequestsExecuteExactlyOnce() {
        val threadCount = 100
        val poolSize = 32
        val uri = "/api/v1/payments/approve"
        val idempotencyKey = "idem-concurrent-key-1"
        val redisKey = "IDEMPOTENCY:$uri:$idempotencyKey"
        redissonClient.getBucket<String>(redisKey).delete()
        concurrencyTargetService.reset()

        val pool = Executors.newFixedThreadPool(poolSize)
        val ready = CountDownLatch(minOf(poolSize, threadCount))
        val start = CountDownLatch(1)
        val done = CountDownLatch(threadCount)

        val successCount = AtomicInteger(0)
        val rejectedCount = AtomicInteger(0)
        val unexpectedErrorCount = AtomicInteger(0)

        val startTime = System.currentTimeMillis()
        repeat(threadCount) {
            pool.submit {
                ready.countDown()
                start.await()
                val request = MockHttpServletRequest().apply {
                    requestURI = uri
                    addHeader("Idempotency-Key", idempotencyKey)
                }
                RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
                try {
                    concurrencyTargetService.approveWithIdempotent("ORD-CONCURRENT-1")
                    successCount.incrementAndGet()
                } catch (e: IdempotencyException) {
                    rejectedCount.incrementAndGet()
                } catch (e: Exception) {
                    unexpectedErrorCount.incrementAndGet()
                } finally {
                    RequestContextHolder.resetRequestAttributes()
                    done.countDown()
                }
            }
        }

        ready.await()
        start.countDown()
        done.await()
        val elapsed = System.currentTimeMillis() - startTime
        pool.shutdown()

        val executedCount = concurrencyTargetService.executedCount.get()
        val finalStatus = redissonClient.getBucket<String>(redisKey).get()

        println("=== Idempotency Concurrency Test Result ===")
        println("With @Idempotent -> executedCount=$executedCount (expected=1), success=${successCount.get()}, rejected=${rejectedCount.get()}, unexpectedError=${unexpectedErrorCount.get()}, status=$finalStatus, elapsed=${elapsed}ms")

        assertThat(executedCount).isEqualTo(1)
        assertThat(successCount.get()).isEqualTo(1)
        assertThat(rejectedCount.get()).isEqualTo(threadCount - 1)
        assertThat(unexpectedErrorCount.get()).isEqualTo(0)
        assertThat(finalStatus).isEqualTo("DONE")
    }

    @Test
    @DisplayName("비즈니스 로직에서 예외가 발생하면 Redis 키가 삭제되어 동일 키로 재시도할 수 있다")
    fun retrySucceedsAfterTransientException() {
        val uri = "/api/v1/payments/approve"
        val idempotencyKey = "idem-retry-key-1"
        val redisKey = "IDEMPOTENCY:$uri:$idempotencyKey"
        redissonClient.getBucket<String>(redisKey).delete()

        val request = MockHttpServletRequest().apply {
            requestURI = uri
            addHeader("Idempotency-Key", idempotencyKey)
        }
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))

        try {
            // 1차 요청: 일시 오류 발생 -> bucket.delete()로 키 삭제
            assertThatThrownBy {
                concurrencyTargetService.approveWithFailureToggle(shouldFail = true)
            }.isInstanceOf(RuntimeException::class.java)

            assertThat(redissonClient.getBucket<String>(redisKey).get()).isNull()

            // 2차 재시도: 동일 키로 정상 처리 후 DONE 저장
            val result = concurrencyTargetService.approveWithFailureToggle(shouldFail = false)
            assertThat(result).isEqualTo("APPROVED")
            assertThat(redissonClient.getBucket<String>(redisKey).get()).isEqualTo("DONE")
        } finally {
            RequestContextHolder.resetRequestAttributes()
        }
    }
}

@Component
class IdempotencyConcurrencyTargetService {
    val executedCount = AtomicInteger(0)

    fun reset() {
        executedCount.set(0)
    }

    @Idempotent
    fun approveWithIdempotent(orderId: String): String {
        executedCount.incrementAndGet()
        Thread.sleep(50L) // PROCESSING 상태 경합 구간 재현
        return "APPROVED:$orderId"
    }

    @Idempotent
    fun approveWithFailureToggle(shouldFail: Boolean): String {
        if (shouldFail) {
            throw RuntimeException("일시적인 PG 통신 오류")
        }
        return "APPROVED"
    }
}
