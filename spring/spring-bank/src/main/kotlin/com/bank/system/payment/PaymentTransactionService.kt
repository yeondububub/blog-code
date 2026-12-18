package com.bank.system.payment

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class PaymentTransactionService(
    private val paymentRepository: PaymentRepository
) {

    @Transactional(readOnly = true)
    fun findByOrderId(orderId: String): Payment? = paymentRepository.findById(orderId).orElse(null)

    @Transactional
    fun prepareApproval(orderId: String): Payment {
        val payment = Payment(orderId = orderId, status = PaymentStatus.PENDING)
        return paymentRepository.save(payment)
    }

    @Transactional
    fun completeApproval(orderId: String, pgTransactionId: String): Payment {
        val payment = paymentRepository.findById(orderId)
            .orElseThrow { IllegalStateException("결제 내역을 찾을 수 없습니다. orderId=$orderId") }
        payment.markApproved(pgTransactionId)
        return paymentRepository.save(payment)
    }

    @Transactional
    fun prepareCancel(orderId: String): Payment {
        val payment = paymentRepository.findById(orderId)
            .orElseThrow { IllegalStateException("결제 내역을 찾을 수 없습니다. orderId=$orderId") }
        payment.markCancelPending()
        return paymentRepository.save(payment)
    }

    @Transactional
    fun completeCancel(orderId: String): Payment {
        val payment = paymentRepository.findById(orderId)
            .orElseThrow { IllegalStateException("결제 내역을 찾을 수 없습니다. orderId=$orderId") }
        payment.markCanceled()
        return paymentRepository.save(payment)
    }
}
