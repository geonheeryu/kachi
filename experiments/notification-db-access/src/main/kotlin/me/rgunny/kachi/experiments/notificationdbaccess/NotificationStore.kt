package me.rgunny.kachi.experiments.notificationdbaccess

import java.time.LocalDateTime

/** 비교 대상이 구현하는 알림 저장소. */
interface NotificationStore {

    /**
     * 발행된 알림을 처리 중으로 바꾸고 이력을 남기는 함수.
     *
     * 다른 처리자가 먼저 바꾼 행이면 `false`다.
     */
    suspend fun claim(notificationId: ByteArray, now: LocalDateTime): Boolean

    /**
     * 선점한 알림을 발송 완료로 바꾸고 이력을 남기는 함수.
     *
     * 선점 시각이 다르면 `false`다.
     */
    suspend fun complete(notificationId: ByteArray, claimedAt: LocalDateTime, now: LocalDateTime): Boolean

    /** 대기 중인 outbox를 최대 `batchSize`건 확정하고 확정한 수를 돌려주는 함수. */
    suspend fun publishPending(batchSize: Int, now: LocalDateTime): Int

    /** 트랜잭션 없이 상태를 조회하는 함수. */
    suspend fun findStatus(notificationId: ByteArray): String

    /** 조회 둘과 이력 추가 다섯을 한 트랜잭션에 하는 함수. */
    suspend fun runMultiStatement(notificationId: ByteArray, now: LocalDateTime)

    /** 느린 조회가 예외로 끝나면 새 트랜잭션에 이력을 남기고 예외를 다시 던지는 함수. */
    suspend fun auditOnFailure(notificationId: ByteArray, sleepSeconds: Double, now: LocalDateTime)

    /** 한 트랜잭션이 커넥션을 `sleepSeconds` 동안 쥐는 함수. */
    suspend fun occupyConnection(notificationId: ByteArray, sleepSeconds: Double)

    /** 세션의 격리 수준과 autocommit 값을 읽는 함수. */
    suspend fun describeSession(): String

    /** 커넥션마다 응답을 처리한 스레드 이름을 모으는 함수. */
    suspend fun findResponseThreads(): Set<String>

    fun poolState(): PoolState

    /** 풀을 닫고 `timeoutSeconds` 안에 닫혔는지 돌려주는 함수. */
    fun close(timeoutSeconds: Long): Boolean

    companion object {

        const val STARTUP_TIMEOUT_MILLIS = 10_000L

        const val RESPONSE_THREAD_SLEEP_SECONDS = 0.05
    }
}
