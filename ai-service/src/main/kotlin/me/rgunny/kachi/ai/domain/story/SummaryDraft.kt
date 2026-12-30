package me.rgunny.kachi.ai.domain.story

import me.rgunny.kachi.ai.domain.llm.LlmProvider
import me.rgunny.kachi.ai.domain.llm.PromptVersion
import me.rgunny.kachi.ai.domain.summary.NewsSummarySentiment

/**
 * 버전으로 확정하기 전의 요약.
 *
 * [model]은 응답이 보고한 모델이고 [requestedModel]은 요청에 실은 모델이다.
 */
data class SummaryDraft(
    val title: String,
    val content: String,
    val sentiment: NewsSummarySentiment,
    val provider: LlmProvider,
    val model: String,
    val requestedModel: String,
    val promptVersion: PromptVersion
) {
    init {
        require(title.isNotBlank()) { "초안 제목은 빈 값일 수 없습니다" }
        require(content.isNotBlank()) { "초안 본문은 빈 값일 수 없습니다" }
    }
}
