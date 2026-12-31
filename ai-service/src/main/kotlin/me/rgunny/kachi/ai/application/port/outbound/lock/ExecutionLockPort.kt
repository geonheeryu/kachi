package me.rgunny.kachi.ai.application.port.outbound.lock

import me.rgunny.kachi.ai.application.port.outbound.lock.model.ExecutionLockOutcome
import me.rgunny.kachi.ai.application.port.outbound.lock.model.ExecutionLockTarget

/**
 * 같은 작업이 동시에 두 번 실행되지 않게 하는 실행 lock의 출력 포트.
 *
 * 소유자가 살아 있는 동안에는 임대 시간이 지나도 lock이 유지되어야 한다(풀리면 같은 작업이 중복 실행됨).
 */
interface ExecutionLockPort {

    suspend fun <T> withLock(
        target: ExecutionLockTarget,
        action: suspend () -> T
    ): ExecutionLockOutcome<T>
}
