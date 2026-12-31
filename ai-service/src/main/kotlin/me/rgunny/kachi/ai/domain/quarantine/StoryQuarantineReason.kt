package me.rgunny.kachi.ai.domain.quarantine

/**
 * story를 격리한 사유.
 */
enum class StoryQuarantineReason {
    /** 한 라운드의 제외 상한에 닿은 뒤 또 나온 입력 탓 실패. */
    REPEATED_INPUT_FAILURE,

    /** 초안에 반영한 기사 수와 저장된 기사 수의 연속된 어긋남. */
    ROUND_INCONSISTENT
}
