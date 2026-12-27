package me.rgunny.kachi.notification.application.port.outbound.idempotency

/**
 * [NotificationDeduplicationPort]가 잡은 멱등 마커가 남아 있는지 읽는 port.
 */
interface NotificationDeduplicationReaderPort {

    /**
     * 마커가 남아 있는지 조회하는 함수.
     *
     * false는 잡은 적이 없거나, 풀렸거나, TTL이 지난 것이다.
     * 저장소를 읽지 못하면 false를 돌려주지 않고 예외를 던진다.
     */
    suspend fun isHeld(key: String): Boolean
}
