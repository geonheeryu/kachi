package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.stereotype.Component

/**
 * 기록한 기사 사본의 수를 [AiMetricContract]대로 기록하는 recorder.
 */
@Component
class StoryArticleMetrics(
    registry: MeterRegistry
) {
    private val pendingCounter: Counter = registry.articleCounter(AiMetricContract.ARTICLES_PENDING)
    private val excludedCounter: Counter = registry.articleCounter(AiMetricContract.ARTICLES_EXCLUDED)

    /**
     * 새로 기록한 기사 하나를 세는 함수.
     */
    fun recordRecorded(excluded: Boolean) {
        (if (excluded) excludedCounter else pendingCounter).increment()
    }

    private fun MeterRegistry.articleCounter(result: String): Counter {
        return counter(AiMetricContract.STORY_ARTICLES, AiMetricContract.TAG_RESULT, result)
    }
}
