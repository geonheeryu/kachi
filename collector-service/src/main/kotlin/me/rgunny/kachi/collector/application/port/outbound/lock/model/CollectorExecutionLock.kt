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
     * 앞선 tick이 끝나기 전에 다음 tick이 같은 행을 다시 조회하지 않게 막는 outbox relay.
     */
    OUTBOX_RELAY("collector-service:outbox-relay", ExecutionLockScope.INSTANCE)
}
