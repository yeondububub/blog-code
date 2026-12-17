package com.bank.system.common

enum class ErrorCode(
    val code: String,
    val message: String
) {
    LOCK_ACQUISITION_FAILED("LOCK_001", "분산 락 획득에 실패했습니다.")
}

class LockAcquisitionException(
    val errorCode: ErrorCode = ErrorCode.LOCK_ACQUISITION_FAILED,
    override val message: String = errorCode.message
) : RuntimeException(message)
