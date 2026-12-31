package me.rgunny.kachi.story.application.port.outbound.lock

import me.rgunny.kachi.story.application.port.outbound.lock.model.ExecutionLockOutcome
import me.rgunny.kachi.story.application.port.outbound.lock.model.ExecutionLockScope
import me.rgunny.kachi.story.application.port.outbound.lock.model.ExecutionLockTarget

/**
 * 같은 작업이 동시에 두 번 실행되지 않게 하는 실행 lock의 출력 포트.
 *
 * lock을 얻은 작업이 끝날 때까지 구현이 lock을 유지해야 한다(풀리면 같은 작업이 중복 실행됨).
 */
interface ExecutionLockPort {

    suspend fun <T> withLock(
        target: ExecutionLockTarget,
        action: suspend () -> T
    ): ExecutionLockOutcome<T>
}
