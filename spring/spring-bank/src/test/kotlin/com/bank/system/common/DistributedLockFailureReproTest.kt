package com.bank.system.common

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.redisson.api.RedissonClient
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.concurrent.TimeUnit

@SpringBootTest
class DistributedLockFailureReproTest @Autowired constructor(
    private val redissonClient: RedissonClient
) {

    @Test
    @DisplayName("leaseTime(1초)을 초과한 뒤 isHeldByCurrentThread 확인 없이 unlock하면 IllegalMonitorStateException이 발생한다")
    fun unlockAfterLeaseTimeThrowsIllegalMonitorStateException() {
        val lock = redissonClient.getLock("LOCK:REPRO:LEASE-EXPIRED")
        val acquired = lock.tryLock(1L, 1L, TimeUnit.SECONDS)
        require(acquired) { "락 획득 실패" }

        val ex = assertThrows<IllegalMonitorStateException> {
            try {
                // leaseTime(1초)을 의도적으로 초과하는 작업 시뮬레이션
                Thread.sleep(1500L)
            } finally {
                // 실패 재현: 현재 스레드 소유 여부 확인 없이 호출
                lock.unlock()
            }
        }

        println("=== IllegalMonitorStateException Stack Trace ===")
        ex.stackTrace.take(8).forEach { println("\tat $it") }
        println("Exception: ${ex::class.qualifiedName}: ${ex.message}")
    }
}
