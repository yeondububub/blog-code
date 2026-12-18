package com.bank.system.payment

import com.bank.system.common.Idempotent
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/payments")
class PaymentController(
    private val paymentFacade: PaymentFacade
) {

    @GetMapping("/{orderId}")
    fun getPayment(
        @PathVariable orderId: String
    ): ResponseEntity<Payment> {
        return ResponseEntity.ok(paymentFacade.getPayment(orderId))
    }

    @Idempotent
    @PostMapping("/{orderId}/approve")
    fun approvePayment(
        @PathVariable orderId: String
    ): ResponseEntity<Payment> {
        return ResponseEntity.ok(paymentFacade.approvePayment(orderId))
    }

    @Idempotent
    @PostMapping("/{orderId}/cancel")
    fun cancelPayment(
        @PathVariable orderId: String
    ): ResponseEntity<Payment> {
        return ResponseEntity.ok(paymentFacade.cancelPayment(orderId))
    }
}
