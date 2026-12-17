package com.bank.system.payment

import java.time.LocalDateTime

enum class PaymentStatus {
    PENDING,
    APPROVED,
    CANCEL_PENDING,
    CANCELED,
    FAILED
}

data class Payment(
    val orderId: String,
    val status: PaymentStatus,
    val pgTransactionId: String? = null,
    val updatedAt: LocalDateTime = LocalDateTime.now()
)
