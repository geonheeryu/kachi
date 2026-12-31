package me.rgunny.kachi.collector.application.port.outbound.lock.model

/**
 * collector-service가 lock으로 보호하는 실행 단위.
 */
enum class CollectorExecutionLock(
    override val key: String,
    override val scope: ExecutionLockScope
) : ExecutionLockTarget {

    /**
     * 외부 provider 호출과 rate limit이 걸려 있어 어느 인스턴스에서든 한 번만 돌아야 하는 뉴스 수집.
     */
    NEWS_COLLECTION("collector-service:news-collection", ExecutionLockScope.CLUSTER),

    /**
     * 같은 인스턴스에서 한 번에 하나만 도는 outbox relay(중복 발행은 저장소의 조건부 쓰기가 막음).
     */
    OUTBOX_RELAY("collector-service:outbox-relay", ExecutionLockScope.INSTANCE)
}
