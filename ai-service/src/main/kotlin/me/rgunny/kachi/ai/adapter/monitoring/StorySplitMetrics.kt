package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import me.rgunny.kachi.ai.domain.story.SplitRejectionReason
import org.springframework.stereotype.Component

/**
 * 분리 요청에 온 응답을 [AiMetricContract]대로 세는 recorder.
 */
@Component
class StorySplitMetrics(
    private val registry: MeterRegistry
) {
    private val acceptedCounter: Counter = counter(AiMetricContract.SPLIT_ACCEPTED, AiMetricContract.SPLIT_REASON_NONE)

    init {
        SplitRejectionReason.entries.forEach { counter(AiMetricContract.SPLIT_REJECTED, it.name) }
    }

    /**
     * 받아들여진 분리 요청 [requestCount]건을 세는 함수.
     */
    fun recordAccepted(requestCount: Int) {
        acceptedCounter.increment(requestCount.toDouble())
    }

    /**
     * 거절된 분리 요청 하나를 세는 함수.
     */
    fun recordRejected(reason: SplitRejectionReason) {
        counter(AiMetricContract.SPLIT_REJECTED, reason.name).increment()
    }

    private fun counter(outcome: String, reason: String): Counter {
        return registry.counter(
            AiMetricContract.STORY_SPLIT_RESOLVED,
            AiMetricContract.TAG_OUTCOME, outcome,
            AiMetricContract.TAG_REASON, reason
        )
    }
}
