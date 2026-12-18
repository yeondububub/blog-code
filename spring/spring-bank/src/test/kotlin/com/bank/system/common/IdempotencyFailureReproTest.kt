package com.bank.system.common

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.redisson.api.RedissonClient
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@SpringBootTest
class IdempotencyFailureReproTest @Autowired constructor(
    private val redissonClient: RedissonClient
) {

    @Test
    @DisplayName("get 후 set으로 멱등성 키를 선점하면 동시 요청 100건에서 중복 실행이 발생한다")
    fun nonAtomicGetThenSetAllowsDuplicateExecution() {
        val redisKey = "IDEMPOTENCY:/api/v1/payments:repro-race-key-1"
        redissonClient.getBucket<String>(redisKey).delete()

        val threadCount = 100
        val poolSize = 32
        val pool = Executors.newFixedThreadPool(poolSize)
        val ready = CountDownLatch(minOf(poolSize, threadCount))
        val start = CountDownLatch(1)
        val done = CountDownLatch(threadCount)
        val executedCount = AtomicInteger(0)

        repeat(threadCount) {
            pool.submit {
                ready.countDown()
                start.await()
                try {
                    val bucket = redissonClient.getBucket<String>(redisKey)
                    // 실패 재현: 조회(get)와 선점(set)이 분리된 상태
                    if (bucket.get() == null) {
                        bucket.set("PROCESSING", 60L, TimeUnit.SECONDS)
                        executedCount.incrementAndGet()
                        Thread.sleep(5L)
                        bucket.set("DONE", 60L, TimeUnit.SECONDS)
                    }
                } finally {
                    done.countDown()
                }
            }
        }

        ready.await()
        start.countDown()
        done.await()
        pool.shutdown()

        println("Non-Atomic get+set -> executedCount=${executedCount.get()} (expected=1)")
        assertThat(executedCount.get()).isGreaterThan(1)
    }
}
