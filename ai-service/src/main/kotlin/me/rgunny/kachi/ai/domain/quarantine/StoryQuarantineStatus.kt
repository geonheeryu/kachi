package me.rgunny.kachi.ai.domain.quarantine

/**
 * story 격리 기록의 상태.
 */
enum class StoryQuarantineStatus {
    QUARANTINED,

    /** 관리자가 해제해 닫힌 기록. */
    RELEASED,

    /** story가 다른 story에 흡수되어 닫힌 기록. */
    MERGED
}
