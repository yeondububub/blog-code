package com.bank.system.payment

import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDateTime

enum class PaymentStatus {
    PENDING,
    APPROVED,
    CANCEL_PENDING,
    CANCELED,
    FAILED
}

@Entity
@Table(name = "payments")
class Payment(
    @Id
    val orderId: String,

    @Enumerated(EnumType.STRING)
    var status: PaymentStatus,

    var pgTransactionId: String? = null,

    var updatedAt: LocalDateTime = LocalDateTime.now(),

    var attemptCount: Int = 0
) {
    fun markApproved(pgTransactionId: String) {
        this.status = PaymentStatus.APPROVED
        this.pgTransactionId = pgTransactionId
        this.updatedAt = LocalDateTime.now()
    }

    fun markCancelPending() {
        this.status = PaymentStatus.CANCEL_PENDING
        this.updatedAt = LocalDateTime.now()
    }

    fun markCanceled() {
        this.status = PaymentStatus.CANCELED
        this.updatedAt = LocalDateTime.now()
    }

    fun incrementAttempt() {
        this.attemptCount += 1
        this.updatedAt = LocalDateTime.now()
    }
}
