package me.rgunny.kachi.ai.contract

/**
 * story를 격리한 사유의 계약 enum.
 */
enum class AiStoryQuarantineReason {
    /** 입력 탓으로 분류된 요약 실패의 반복. */
    REPEATED_INPUT_FAILURE,

    /** 요약에 넣은 기사 수와 저장된 기사 수의 반복된 어긋남. */
    ROUND_INCONSISTENT
}
