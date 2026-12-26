package me.rgunny.kachi.ai.adapter.monitoring

import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.application.port.inbound.story.SummarizeStoryUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.SummarizeStoryCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.SummarizeStoryResult
import me.rgunny.kachi.ai.domain.run.AiFailureReason

/**
 * story 요약 하나의 결과를 기록하는 [SummarizeStoryUseCase] 데코레이터.
 */
class MeteredSummarizeStoryUseCase(
    private val delegate: SummarizeStoryUseCase,
    private val metrics: StorySummaryMetrics
) : SummarizeStoryUseCase {

    override suspend fun summarize(command: SummarizeStoryCommand): SummarizeStoryResult {
        val result = try {
            delegate.summarize(command)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            metrics.recordSummaryFailed(failureReasonOf(error))
            throw error
        }
        metrics.recordSummary(result)

        return result
    }

    private fun failureReasonOf(error: Exception): AiFailureReason {
        return when (error) {
            is LlmProviderException -> AiFailureReason.of(error.failure.code)
            else -> AiFailureReason.UNKNOWN
        }
    }
}
