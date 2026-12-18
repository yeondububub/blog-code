package com.bank.system.payment

import com.bank.system.common.DistributedLock
import org.springframework.stereotype.Service

@Service
class PaymentFacade(
    private val paymentTransactionService: PaymentTransactionService,
    private val pgPort: PgPort
) {

    fun getPayment(orderId: String): Payment {
        return paymentTransactionService.findByOrderId(orderId)
            ?: throw IllegalArgumentException("결제 내역을 찾을 수 없습니다. orderId=$orderId")
    }

    @DistributedLock(prefix = "ORDER", key = "#orderId")
    fun approvePayment(
        orderId: String,
        requesterId: Long? = null,
        isAdmin: Boolean = false
    ): Payment {
        // 1단계: 승인 준비 (TX 1) -> 2단계: PG사 승인 API 호출 -> 3단계: 최종 반영 (TX 2)
        paymentTransactionService.prepareApproval(orderId)
        val pgTransactionId = pgPort.requestApproval(orderId)
        return paymentTransactionService.completeApproval(orderId, pgTransactionId)
    }

    @DistributedLock(prefix = "ORDER", key = "#orderId")
    fun cancelPayment(
        orderId: String,
        requesterId: Long? = null,
        isAdmin: Boolean = false
    ): Payment {
        // 1단계: 취소 준비 (TX 1) -> 2단계: PG사 취소 요청 -> 3단계: 최종 반영 (TX 2)
        val prepared = paymentTransactionService.prepareCancel(orderId)
        pgPort.requestCancel(orderId, prepared.pgTransactionId)
        return paymentTransactionService.completeCancel(orderId)
    }
}
