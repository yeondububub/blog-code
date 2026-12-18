package com.bank.system.common

import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ResponseStatus

@ResponseStatus(HttpStatus.CONFLICT)
class IdempotencyException(
    override val message: String
) : RuntimeException(message)
