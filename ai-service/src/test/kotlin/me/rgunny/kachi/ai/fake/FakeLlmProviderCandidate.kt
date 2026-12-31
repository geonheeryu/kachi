package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.adapter.outbound.llm.LlmProviderCandidate
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmKeywordExpansionResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmStorySummaryResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreviousStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.StorySummaryArticle
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.llm.LlmFailure
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import java.time.Instant

/**
 * 가용성을 직접 지정할 수 있는 failover 후보 fake.
 */
class FakeLlmProviderCandidate(
    override val model: LlmModel
) : NamedLlmProviderPort(model.qualifiedCode, model.provider), LlmProviderCandidate {
    var blockedBy: String? = null

    override fun isLikelyAvailable(now: Instant): Boolean = blockedBy == null

    override fun blockedReason(now: Instant): String = blockedBy ?: NOT_BLOCKED

    override suspend fun expandKeyword(
        keyword: AiKeyword,
        maxExpansions: Int
    ): LlmKeywordExpansionResult {
        rejectIfBlocked()

        return super.expandKeyword(keyword, maxExpansions)
    }

    override suspend fun summarizeStory(
        keywords: List<AiKeyword>,
        previousSummary: PreviousStorySummary?,
        articles: List<StorySummaryArticle>
    ): LlmStorySummaryResult {
        rejectIfBlocked()

        return super.summarizeStory(keywords, previousSummary, articles)
    }

    private fun rejectIfBlocked() {
        val reason = blockedBy ?: return

        throw LlmProviderException(
            LlmFailure(
                code = LlmFailureCode.LLM_NOT_PERMITTED,
                model = model,
                message = "${LlmFailureCode.LLM_NOT_PERMITTED.defaultMessage}: $reason"
            )
        )
    }

    private companion object {
        const val NOT_BLOCKED = "not-blocked"
    }
}
