package me.rgunny.kachi.collector.application.port.outbound.lock.model

import java.time.Instant

/**
 * lock을 쥐고 있는 실행의 최소 정보.
 */
data class ExecutionLockHolder(
    val acquiredAt: Instant,
    val owner: String
)

/**
 * 실행 lock을 거친 요청의 결과.
 */
sealed interface ExecutionLockOutcome<out T> {

    /**
     * lock을 획득해 작업이 실행된 결과.
     */
    data class Executed<T>(
        val value: T
    ) : ExecutionLockOutcome<T>

    /**
     * 다른 실행이 lock을 쥐고 있어 작업을 실행하지 않은 결과.
     */
    data class AlreadyHeld(
        val holder: ExecutionLockHolder
    ) : ExecutionLockOutcome<Nothing>

    /**
     * lock을 확인할 수 없어 작업을 실행하지 않은 결과.
     */
    data class Unavailable(
        val cause: Throwable
    ) : ExecutionLockOutcome<Nothing>
}
