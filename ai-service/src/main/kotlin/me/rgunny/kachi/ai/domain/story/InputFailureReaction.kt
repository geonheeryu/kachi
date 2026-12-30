package me.rgunny.kachi.ai.domain.story

/**
 * 입력 탓으로 실패한 묶음에 라운드가 할 일.
 */
enum class InputFailureReaction {
    /** 줄인 묶음으로 하는 재호출. */
    SHRINK,

    /** 같은 기사 한 건으로 하는 재호출. */
    RETRY,

    /** 그 기사의 요약 제외. */
    EXCLUDE,

    /** story의 격리. */
    QUARANTINE
}
