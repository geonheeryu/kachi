package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import me.rgunny.kachi.ai.domain.llm.LlmProvider
import me.rgunny.kachi.ai.domain.llm.PromptVersion
import me.rgunny.kachi.ai.domain.story.SummaryDraft
import me.rgunny.kachi.ai.domain.summary.NewsSummarySentiment

/**
 * 요약 라운드 안에 두는 초안.
 */
data class SummaryDraftMongoDocument(
    val title: String,
    val content: String,
    val sentiment: NewsSummarySentiment,
    val provider: String,
    val model: String,
    val requestedModel: String,
    val promptVersion: String
) {

    fun toDomain(): SummaryDraft {
        return SummaryDraft(
            title = title,
            content = content,
            sentiment = sentiment,
            provider = LlmProvider.ofCode(provider),
            model = model,
            requestedModel = requestedModel,
            promptVersion = PromptVersion.of(promptVersion)
        )
    }

    companion object {
        fun fromDomain(draft: SummaryDraft): SummaryDraftMongoDocument {
            return SummaryDraftMongoDocument(
                title = draft.title,
                content = draft.content,
                sentiment = draft.sentiment,
                provider = draft.provider.code,
                model = draft.model,
                requestedModel = draft.requestedModel,
                promptVersion = draft.promptVersion.value
            )
        }
    }
}
