package com.bank.system.payment

import org.springframework.stereotype.Component
import java.util.UUID

interface PgPort {
    fun requestApproval(orderId: String): String
    fun requestCancel(orderId: String, pgTransactionId: String?)
}

@Component
class StubPgPort : PgPort {
    override fun requestApproval(orderId: String): String {
        return "PG-${UUID.randomUUID().toString().substring(0, 8).uppercase()}"
    }

    override fun requestCancel(orderId: String, pgTransactionId: String?) {
        // 외부 PG 취소 API 호출 시뮬레이션
    }
}
