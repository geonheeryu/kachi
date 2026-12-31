package me.rgunny.kachi.ai.adapter.outbound.lock

import me.rgunny.kachi.ai.application.port.outbound.lock.model.ExecutionLockHolder
import me.rgunny.kachi.ai.application.port.outbound.lock.model.ExecutionLockOutcome
import me.rgunny.kachi.ai.application.port.outbound.lock.ExecutionLockPort
import me.rgunny.kachi.ai.application.port.outbound.lock.model.ExecutionLockTarget
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * 이 인스턴스 안에서만 유효한 실행 lock.
 */
class InMemoryExecutionLockAdapter(
    private val clock: Clock
) : ExecutionLockPort {

    private val holders = ConcurrentHashMap<String, ExecutionLockHolder>()

    override suspend fun <T> withLock(
        target: ExecutionLockTarget,
        action: suspend () -> T
    ): ExecutionLockOutcome<T> {
        // 1. 확인과 채움을 한 연산으로 묶어 동시에 들어온 요청 중 하나만 통과시킨다.
        val holder = ExecutionLockHolder(acquiredAt = Instant.now(clock), owner = LOCAL_OWNER)
        val currentHolder = holders.putIfAbsent(target.key, holder)
        if (currentHolder != null) {
            return ExecutionLockOutcome.AlreadyHeld(currentHolder)
        }

        // 2. lock을 얻은 요청만 작업을 실행한다.
        return try {
            ExecutionLockOutcome.Executed(action())
        } finally {
            // 3. 작업이 예외로 끝나도 자기가 넣은 lock을 푼다.
            holders.remove(target.key, holder)
        }
    }

    private companion object {
        const val LOCAL_OWNER = "this-instance"
    }
}
