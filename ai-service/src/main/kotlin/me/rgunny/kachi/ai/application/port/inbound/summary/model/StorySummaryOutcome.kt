package me.rgunny.kachi.ai.application.port.inbound.summary.model

/**
 * 맡은 story를 내려놓은 까닭.
 */
enum class StorySummaryOutcome {
    /** 라운드를 닫고 요약 버전을 만듦. */
    VERSION_CREATED,

    /** 실은 기사가 없어 버전 없이 라운드를 닫음. */
    CLOSED_WITHOUT_VERSION,

    /** story를 격리함. */
    QUARANTINED,

    /** 일시 실패로 요약을 미룸. */
    POSTPONED,

    /** 한 번에 맡을 수 있는 양을 채워 남은 요약을 다음 차례로 넘김. */
    YIELDED,

    /** 저장을 되풀이하다 맡은 시한이 지남. */
    CLAIM_EXPIRED,

    /** 다른 워커가 이어 맡았거나 story가 흡수됨. */
    CLAIM_LOST
}
