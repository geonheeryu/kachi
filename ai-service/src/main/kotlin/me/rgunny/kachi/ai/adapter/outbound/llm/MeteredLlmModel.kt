package me.rgunny.kachi.ai.adapter.outbound.llm

import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.ai.adapter.monitoring.LlmMetrics
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmKeywordExpansionResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmStorySummaryResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreparedLlmStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreviousStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.StorySummaryArticle
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmUse

/**
 * 후보 모델 호출의 결과와 시간을 [LlmMetrics]로 기록하는 데코레이터.
 *
 * 차단 장치의 바깥을 감싸야 막힌 호출도 기록된다.
 * 취소는 기록하지 않는다.
 */
class MeteredLlmModel(
    private val delegate: LlmProviderCandidate,
    private val metrics: LlmMetrics
) : LlmProviderCandidate {

    override val model: LlmModel = delegate.model

    override fun prepareStorySummary(): PreparedLlmStorySummary {
        return MeteredPreparedStorySummary(plan = delegate.prepareStorySummary().plan, model = this)
    }

    override suspend fun expandKeyword(
        keyword: AiKeyword,
        maxExpansions: Int
    ): LlmKeywordExpansionResult {
        return metered(LlmUse.KEYWORD_EXPANSION) { delegate.expandKeyword(keyword, maxExpansions) }
    }

    override suspend fun summarizeStory(
        keywords: List<AiKeyword>,
        previousSummary: PreviousStorySummary?,
        articles: List<StorySummaryArticle>
    ): LlmStorySummaryResult {
        return metered(LlmUse.STORY_SUMMARY) { delegate.summarizeStory(keywords, previousSummary, articles) }
    }

    override fun isLikelyAvailable(now: Instant): Boolean = delegate.isLikelyAvailable(now)

    override fun blockedReason(now: Instant): String = delegate.blockedReason(now)

    private suspend fun <T> metered(use: LlmUse, call: suspend () -> T): T {
        val startedAt = System.nanoTime()

        return try {
            val result = call()
            metrics.recordCallSucceeded(model, use, elapsed(startedAt))
            result
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (exception: LlmProviderException) {
            metrics.recordCallFailed(model, use, exception.failure.code, elapsed(startedAt))
            throw exception
        } catch (exception: Exception) {
            metrics.recordCallFailed(model, use, LlmFailureCode.LLM_UNKNOWN_ERROR, elapsed(startedAt))
            throw exception
        }
    }

    private fun elapsed(startedAt: Long): Duration = Duration.ofNanos(System.nanoTime() - startedAt)
}
