package me.rgunny.kachi.ai.contract

/**
 * 요약에 실패해 story 격리를 일으킨 기사 한 건의 계약.
 */
data class AiFailedStoryArticle(
    val newsId: String,
    val title: String,
    val source: String,
    val url: String,
    /** 모델 후보별 시도(응답으로 요약 초안을 만들지 못한 실패면 빈 목록). */
    val attempts: List<AiLlmAttempt>
)
