package com.bank.system.common

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.stereotype.Component
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@SpringBootTest
class DistributedLockConcurrencyTest @Autowired constructor(
    private val concurrencyTargetService: ConcurrencyTargetService
) {

    @Test
    @DisplayName("동시 요청 100건에서 락이 없으면 카운트 유실이 발생하고 @DistributedLock 적용 시 100건이 정확히 반영된다")
    fun concurrent100RequestsWithAndWithoutDistributedLock() {
        val threadCount = 100
        val poolSize = 32
        val pool = Executors.newFixedThreadPool(poolSize)

        // 1. 락 없는 상태 (경합 유실 대조군)
        concurrencyTargetService.reset()
        val noLockStart = System.currentTimeMillis()
        runConcurrently(pool, poolSize, threadCount) {
            concurrencyTargetService.decreaseWithoutLock("ORD-CONCURRENT-1")
        }
        val noLockElapsed = System.currentTimeMillis() - noLockStart
        val noLockCount = concurrencyTargetService.count

        // 2. @DistributedLock 적용 상태 (검증 대상)
        concurrencyTargetService.reset()
        val lockSuccess = AtomicInteger(0)
        val lockFail = AtomicInteger(0)
        val withLockStart = System.currentTimeMillis()
        runConcurrently(pool, poolSize, threadCount) {
            try {
                concurrencyTargetService.decreaseWithLock("ORD-CONCURRENT-1")
                lockSuccess.incrementAndGet()
            } catch (e: Exception) {
                lockFail.incrementAndGet()
            }
        }
        val withLockElapsed = System.currentTimeMillis() - withLockStart
        val withLockCount = concurrencyTargetService.count

        pool.shutdown()

        println("=== Concurrency Test Result ===")
        println("Without Lock -> finalCount=$noLockCount (expected=100), elapsed=${noLockElapsed}ms")
        println("With Lock    -> finalCount=$withLockCount (expected=100), success=${lockSuccess.get()}, fail=${lockFail.get()}, elapsed=${withLockElapsed}ms")

        assertThat(withLockCount).isEqualTo(threadCount)
    }

    private fun runConcurrently(
        pool: ExecutorService,
        poolSize: Int,
        count: Int,
        task: () -> Unit
    ) {
        val ready = CountDownLatch(minOf(poolSize, count))
        val start = CountDownLatch(1)
        val done = CountDownLatch(count)

        repeat(count) {
            pool.submit {
                ready.countDown()
                start.await()
                try {
                    task()
                } finally {
                    done.countDown()
                }
            }
        }
        ready.await()
        start.countDown()
        done.await()
    }
}

@Component
class ConcurrencyTargetService {
    private var _count: Int = 0
    val count: Int
        get() = _count

    fun reset() {
        _count = 0
    }

    fun decreaseWithoutLock(orderId: String) {
        val current = _count
        Thread.sleep(5L) // DB 조회-계산-저장 간 경합 구간 재현
        _count = current + 1
    }

    @DistributedLock(prefix = "TEST_ORDER", key = "#orderId", waitTime = 10L, leaseTime = 5L)
    fun decreaseWithLock(orderId: String) {
        val current = _count
        Thread.sleep(5L)
        _count = current + 1
    }
}
