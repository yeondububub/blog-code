package com.bank.system.common

import org.aspectj.lang.ProceedingJoinPoint
import org.aspectj.lang.annotation.Around
import org.aspectj.lang.annotation.Aspect
import org.aspectj.lang.reflect.MethodSignature
import org.redisson.api.RedissonClient
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import java.util.concurrent.TimeUnit

@Aspect
@Component
// DistributedLockAop(HIGHEST_PRECEDENCE + 1)보다 먼저 실행되도록 최상위 우선순위 고정
@Order(Ordered.HIGHEST_PRECEDENCE)
class IdempotencyAop(
    private val redissonClient: RedissonClient
) {
    @Around("@annotation(com.bank.system.common.Idempotent)")
    fun checkIdempotency(joinPoint: ProceedingJoinPoint): Any? {
        val signature = joinPoint.signature as MethodSignature
        val method = signature.method
        val idempotent = method.getAnnotation(Idempotent::class.java)
            ?: throw IllegalStateException("Idempotent annotation not found on method ${method.name}")

        // 1. 컨트롤러 시그니처에 HttpServletRequest를 강제하지 않기 위해 RequestContextHolder에서 조회
        val requestAttributes = RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes
        val request = requestAttributes?.request ?: return joinPoint.proceed()

        val idempotencyKey = request.getHeader(idempotent.headerName)
        if (idempotencyKey.isNullOrBlank()) {
            throw IllegalArgumentException("${idempotent.headerName} 헤더가 누락되었습니다.")
        }

        // 2. URI를 키에 포함해 서로 다른 API 간 동일 키 충돌 방지
        val redisKey = "IDEMPOTENCY:${request.requestURI}:$idempotencyKey"
        val bucket = redissonClient.getBucket<String>(redisKey)

        // 3. Redis SET NX EX(trySet)로 키가 없을 때만 원자적으로 PROCESSING 상태 선점
        val isFirstRequest = bucket.trySet("PROCESSING", idempotent.ttlSeconds, TimeUnit.SECONDS)
        if (!isFirstRequest) {
            val status = bucket.get()
            if (status == "PROCESSING") {
                throw IdempotencyException("요청이 이미 처리 중입니다. 잠시 후 다시 시도해주세요.")
            } else if (status == "DONE") {
                throw IdempotencyException("이미 성공적으로 처리 완료된 요청입니다.")
            } else {
                throw IdempotencyException("요청 처리 상태를 알 수 없습니다.")
            }
        }

        return try {
            val result = joinPoint.proceed()
            bucket.set("DONE", idempotent.ttlSeconds, TimeUnit.SECONDS)
            result
        } catch (ex: Exception) {
            // 4. 비즈니스 로직 실패 시 키를 삭제해 클라이언트가 동일 키로 재시도할 수 있게 복구
            bucket.delete()
            throw ex
        }
    }
}
