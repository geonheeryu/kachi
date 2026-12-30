package me.rgunny.kachi.ai.domain.story

/**
 * story 기사 사본을 요약에서 다루는 상태.
 */
enum class AiStoryArticleStatus {
    /** 요약에 싣는 기사(워터마크 위면 미요약, 아래면 요약됨). */
    ACTIVE,

    /** 같은 story에 같은 제목이 이미 있어 저장만 하는 기사. */
    REPEATED,

    /** 요약하지 못해 뺀 기사(워터마크가 지나간다). */
    EXCLUDED,

    /** 분리 요청의 응답을 기다리느라 요약에 싣지 않는 기사(워터마크가 지나간다). */
    SPLIT_PENDING
}
