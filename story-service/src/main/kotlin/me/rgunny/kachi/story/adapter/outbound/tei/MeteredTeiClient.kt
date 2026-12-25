package me.rgunny.kachi.story.adapter.outbound.tei

import java.time.Duration
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.story.adapter.monitoring.StoryMetrics
import me.rgunny.kachi.story.adapter.outbound.tei.dto.TeiInfoResponse
import me.rgunny.kachi.story.application.exception.InferenceException
import me.rgunny.kachi.story.domain.inference.InferenceFailureCode
import me.rgunny.kachi.story.domain.inference.InferenceTarget

/**
 * 추론 서버 호출의 결과와 시간을 [StoryMetrics]로 기록하는 데코레이터.
 *
 * [GuardedTeiClient]의 바깥을 감싸야 서킷이 막은 호출도 기록된다.
 */
class MeteredTeiClient(
    private val delegate: TeiClient,
    private val target: InferenceTarget,
    private val metrics: StoryMetrics
) : TeiClient {

    init {
        metrics.registerInferenceCalls(target)
    }

    override suspend fun embed(texts: List<String>): List<FloatArray> {
        return metered { delegate.embed(texts) }
    }

    override suspend fun rerank(query: String, texts: List<String>): List<Double> {
        return metered { delegate.rerank(query, texts) }
    }

    override suspend fun info(): TeiInfoResponse = delegate.info()

    private suspend fun <T> metered(call: suspend () -> T): T {
        val startedAt = System.nanoTime()

        return try {
            val result = call()
            metrics.recordInferenceCallSucceeded(target, elapsed(startedAt))
            result
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: InferenceException) {
            metrics.recordInferenceCallFailed(target, exception.failure.code, elapsed(startedAt))
            throw exception
        } catch (exception: Exception) {
            metrics.recordInferenceCallFailed(target, InferenceFailureCode.INFERENCE_UNKNOWN_ERROR, elapsed(startedAt))
            throw exception
        }
    }

    private fun elapsed(startedAt: Long): Duration {
        return Duration.ofNanos(System.nanoTime() - startedAt)
    }
}
