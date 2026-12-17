package com.bank.system.payment

import org.springframework.stereotype.Service
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

@Service
class PaymentTransactionService {

    private val store = ConcurrentHashMap<String, Payment>()

    fun prepareApproval(orderId: String): Payment {
        val payment = Payment(orderId = orderId, status = PaymentStatus.PENDING)
        store[orderId] = payment
        return payment
    }

    fun completeApproval(orderId: String, pgTransactionId: String): Payment {
        val approved = Payment(
            orderId = orderId,
            status = PaymentStatus.APPROVED,
            pgTransactionId = pgTransactionId,
            updatedAt = LocalDateTime.now()
        )
        store[orderId] = approved
        return approved
    }

    fun prepareCancel(orderId: String): Payment {
        val existing = store[orderId]
            ?: throw IllegalStateException("결제 내역을 찾을 수 없습니다. orderId=$orderId")
        val cancelPending = existing.copy(
            status = PaymentStatus.CANCEL_PENDING,
            updatedAt = LocalDateTime.now()
        )
        store[orderId] = cancelPending
        return cancelPending
    }

    fun completeCancel(orderId: String): Payment {
        val existing = store[orderId]
            ?: throw IllegalStateException("결제 내역을 찾을 수 없습니다. orderId=$orderId")
        val canceled = existing.copy(
            status = PaymentStatus.CANCELED,
            updatedAt = LocalDateTime.now()
        )
        store[orderId] = canceled
        return canceled
    }
}
