package com.bank.system.common

import com.bank.system.payment.Payment
import com.bank.system.payment.PaymentFacade
import com.bank.system.payment.PaymentRepository
import com.bank.system.payment.PaymentStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.redisson.api.RedissonClient
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@SpringBootTest
class DistributedLockTransactionOrderTest @Autowired constructor(
    private val transactionalLockService: TransactionalLockTestService,
    private val paymentFacade: PaymentFacade,
    private val paymentRepository: PaymentRepository,
    private val redissonClient: RedissonClient
) {

    @Test
    @DisplayName("@Order(HIGHEST_PRECEDENCE + 1) 덕분에 트랜잭션 커밋(afterCommit) 시점까지 락을 유지하고 커밋 완료 후 해제한다")
    fun distributedLockCommitsTransactionBeforeUnlock() {
        val orderId = "ORD-TX-ORDER-1"
        paymentRepository.save(Payment(orderId = orderId, status = PaymentStatus.PENDING))

        val lockHeldAtAfterCommit = AtomicBoolean(false)
        val transactionActiveInsideMethod = AtomicBoolean(false)

        transactionalLockService.incrementWithLockAndTx(
            orderId = orderId,
            onInside = { txActive -> transactionActiveInsideMethod.set(txActive) },
            onAfterCommit = { held -> lockHeldAtAfterCommit.set(held) }
        )

        val lock = redissonClient.getLock("LOCK:TX_ORDER:$orderId")
        val saved = paymentRepository.findById(orderId).orElseThrow()

        println("=== Lock + Transaction Order Result ===")
        println("txActiveInsideMethod=${transactionActiveInsideMethod.get()}, lockHeldAtAfterCommit=${lockHeldAtAfterCommit.get()}, lockStillLockedAfterReturn=${lock.isLocked}, attemptCount=${saved.attemptCount}")

        assertThat(transactionActiveInsideMethod.get()).isTrue()
        assertThat(lockHeldAtAfterCommit.get()).isTrue()
        assertThat(lock.isLocked).isFalse()
        assertThat(saved.attemptCount).isEqualTo(1)
    }

    @Test
    @DisplayName("@DistributedLock과 @Transactional을 함께 적용하면 H2 DB 동시 갱신 100건이 유실 없이 커밋된다")
    fun concurrent100DbUpdatesWithLockAndTransaction() {
        val orderId = "ORD-TX-CONCURRENT-1"
        paymentRepository.save(Payment(orderId = orderId, status = PaymentStatus.PENDING))

        val threadCount = 100
        val poolSize = 32
        val pool = Executors.newFixedThreadPool(poolSize)
        val ready = CountDownLatch(minOf(poolSize, threadCount))
        val start = CountDownLatch(1)
        val done = CountDownLatch(threadCount)

        val startTime = System.currentTimeMillis()
        repeat(threadCount) {
            pool.submit {
                ready.countDown()
                start.await()
                try {
                    transactionalLockService.incrementWithLockAndTx(orderId)
                } finally {
                    done.countDown()
                }
            }
        }

        ready.await()
        start.countDown()
        done.await()
        val elapsed = System.currentTimeMillis() - startTime
        pool.shutdown()

        val saved = paymentRepository.findById(orderId).orElseThrow()
        println("=== DB Concurrency Test Result (H2 + @Transactional + @DistributedLock) ===")
        println("attemptCount=${saved.attemptCount} (expected=$threadCount), elapsed=${elapsed}ms")

        assertThat(saved.attemptCount).isEqualTo(threadCount)
    }

    @Test
    @DisplayName("PaymentFacade의 approvePayment와 cancelPayment가 DB 트랜잭션을 거쳐 상태를 정상 전이한다")
    fun paymentFacadeApproveAndCancelWithDbTransaction() {
        val orderId = "ORD-FACADE-TX-1"

        val approved = paymentFacade.approvePayment(orderId)
        assertThat(approved.status).isEqualTo(PaymentStatus.APPROVED)
        assertThat(approved.pgTransactionId).isNotBlank()

        val canceled = paymentFacade.cancelPayment(orderId)
        assertThat(canceled.status).isEqualTo(PaymentStatus.CANCELED)

        val persisted = paymentRepository.findById(orderId).orElseThrow()
        assertThat(persisted.status).isEqualTo(PaymentStatus.CANCELED)
    }
}

@Service
class TransactionalLockTestService(
    private val paymentRepository: PaymentRepository,
    private val redissonClient: RedissonClient
) {

    @DistributedLock(prefix = "TX_ORDER", key = "#orderId", waitTime = 10L, leaseTime = 5L)
    @Transactional
    fun incrementWithLockAndTx(
        orderId: String,
        onInside: (Boolean) -> Unit = {},
        onAfterCommit: (Boolean) -> Unit = {}
    ) {
        onInside(TransactionSynchronizationManager.isActualTransactionActive())

        val lock = redissonClient.getLock("LOCK:TX_ORDER:$orderId")
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCommit() {
                onAfterCommit(lock.isHeldByCurrentThread)
            }
        })

        val payment = paymentRepository.findById(orderId).orElseThrow()
        payment.incrementAttempt()
        paymentRepository.save(payment)
    }
}
