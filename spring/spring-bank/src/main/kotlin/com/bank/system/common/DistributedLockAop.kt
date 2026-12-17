package com.bank.system.common

import org.aspectj.lang.ProceedingJoinPoint
import org.aspectj.lang.annotation.Around
import org.aspectj.lang.annotation.Aspect
import org.aspectj.lang.reflect.MethodSignature
import org.redisson.api.RedissonClient
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.expression.spel.standard.SpelExpressionParser
import org.springframework.expression.spel.support.StandardEvaluationContext
import org.springframework.stereotype.Component

@Aspect
@Component
// @Idempotent(HIGHEST_PRECEDENCE) 다음이자 @Transactional보다 먼저 실행되도록 순서 고정
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class DistributedLockAop(
    private val redissonClient: RedissonClient
) {

    // 파서 인스턴스는 스레드 안전하므로 필드로 재사용
    private val parser = SpelExpressionParser()

    @Around("@annotation(com.bank.system.common.DistributedLock)")
    fun lock(joinPoint: ProceedingJoinPoint): Any? {
        val signature = joinPoint.signature as MethodSignature
        val method = signature.method
        val distributedLock = method.getAnnotation(DistributedLock::class.java)
            ?: throw IllegalStateException("DistributedLock annotation not found on method ${method.name}")

        // 1. 메서드 파라미터 이름과 인자를 SpEL 컨텍스트에 바인딩 (-java-parameters 컴파일 옵션 필요)
        val context = StandardEvaluationContext().apply {
            val parameterNames = signature.parameterNames
            val args = joinPoint.args
            for (i in parameterNames.indices) {
                setVariable(parameterNames[i], args[i])
            }
        }

        // 2. 평가 결과가 null이면 잘못된 공통 락 키 생성을 막기 위해 즉시 예외 발생
        val dynamicKey = parser.parseExpression(distributedLock.key).getValue(context)?.toString()
            ?: throw IllegalArgumentException("DistributedLock key evaluation returned null on method ${method.name}")

        // 3. prefix 지정 시 서로 다른 메서드 간 동일 리소스 락 공유
        val namespace = distributedLock.prefix.ifBlank { method.name }
        val lockName = "LOCK:$namespace:$dynamicKey"
        val lock = redissonClient.getLock(lockName)

        return try {
            val available: Boolean = lock.tryLock(
                distributedLock.waitTime,
                distributedLock.leaseTime,
                distributedLock.timeUnit
            )

            if (!available) {
                throw LockAcquisitionException()
            }

            joinPoint.proceed()
        } finally {
            // 4. 현재 스레드가 락을 실제로 점유 중인 경우에만 해제
            if (lock.isHeldByCurrentThread) {
                lock.unlock()
            }
        }
    }
}
