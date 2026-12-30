package me.rgunny.kachi.ai.domain.story

/**
 * 기사를 요약에서 제외한 사유.
 */
enum class ArticleExclusionReason {
    /** 시도한 모델 후보 전부가 이 기사의 입력 탓으로 실패. */
    INPUT_FAILURE,

    /** 모델의 응답으로 요약 초안을 만들지 못함. */
    INVALID_DRAFT,

    /** 관리자가 직접 뺌. */
    MANUAL
}
