package me.rgunny.kachi.gateway.application.port.outbound.session

/**
 * 한 세션의 겹친 재발급을 하나로 묶는 lock의 출력 포트.
 *
 * 모든 gateway 인스턴스가 같은 lock을 쓴다.
 */
interface RefreshLockPort {

    /** lock을 얻어 그 lock을 풀 때 쓸 값을 받는 함수(다른 요청이 쥐고 있으면 null). */
    fun tryAcquire(sessionId: String): String?

    /** [owner]가 쥔 lock만 푸는 함수. */
    fun release(sessionId: String, owner: String)
}
