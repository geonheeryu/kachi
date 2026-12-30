package me.rgunny.kachi.ai.application.port.inbound.story.model

/**
 * 요약을 실행하지 않고 끝낸 이유.
 */
enum class StorySummarySkipReason {
    /** 요약할 미요약 기사가 없는 story(상태 없음·흡수됨 포함). */
    NO_PENDING,

    /** 격리 상태인 story. */
    QUARANTINED,

    /** 다른 실행이 먼저 요약했거나 다른 story에 합쳐진 story. */
    SUPERSEDED
}
