package me.rgunny.kachi.notification.routing.domain

/**
 * routing job이 fan-out하는 이벤트의 종류.
 */
enum class RoutingJobKind {
    SUMMARY,      // 요약 생성 -> 키워드 구독자 x 채널
    QUARANTINE,   // story 격리 -> 관리자 x 채널
    EXCLUSION,    // 기사 제외 -> 관리자 x 채널
}
