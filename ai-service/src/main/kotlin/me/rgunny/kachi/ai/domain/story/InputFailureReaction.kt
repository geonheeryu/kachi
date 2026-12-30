package me.rgunny.kachi.ai.domain.story

/**
 * 입력 탓으로 실패한 묶음에 라운드가 할 일.
 */
enum class InputFailureReaction {
    /** 묶음을 줄여 다시 부른다. */
    SHRINK,

    /** 같은 기사 한 건으로 다시 부른다. */
    RETRY,

    /** 그 기사를 요약에서 제외한다. */
    EXCLUDE,

    /** story를 격리한다. */
    QUARANTINE
}
