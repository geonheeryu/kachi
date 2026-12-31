package me.rgunny.kachi.ai.application.port.outbound.summary.model

/**
 * 묶음을 반영한 요약 초안을 버린 까닭.
 */
enum class DraftDiscardReason {
    /** 초안에 실은 기사 수가 저장된 기사 수와 다름. */
    ARTICLE_COUNT_MISMATCH,

    /** 초안에 실은 기사가 분리로 떠남. */
    ARTICLE_MOVED,

    /** 초안에 실은 기사를 관리자가 뺌. */
    ARTICLE_EXCLUDED,

    /** story가 다른 story에 흡수됨. */
    STORY_MERGED,

    /** story를 격리함. */
    STORY_QUARANTINED
}
