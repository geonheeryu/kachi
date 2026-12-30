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
    private val repeatedCounter: Counter = registry.articleCounter(AiMetricContract.ARTICLES_REPEATED)

    private val replayedCounter: Counter = registry.duplicateCounter(otherStory = false)
    private val movedCounter: Counter = registry.duplicateCounter(otherStory = true)

    /**
     * 새로 기록한 기사 하나를 세는 함수.
     */
    fun recordRecorded(repeated: Boolean) {
        (if (repeated) repeatedCounter else pendingCounter).increment()
    }

    /**
     * 이미 기록되어 버린 기사 하나를 세는 함수.
     *
     * [otherStory]는 그 기사가 이벤트의 story와 다른 story에 놓여 있는지다.
     */
    fun recordDuplicated(otherStory: Boolean) {
        (if (otherStory) movedCounter else replayedCounter).increment()
    }

    private fun MeterRegistry.articleCounter(result: String): Counter {
        return counter(AiMetricContract.STORY_ARTICLES, AiMetricContract.TAG_RESULT, result)
    }

    private fun MeterRegistry.duplicateCounter(otherStory: Boolean): Counter {
        return counter(AiMetricContract.STORY_ARTICLES_DUPLICATED, AiMetricContract.TAG_OTHER_STORY, otherStory.toString())
    }
}
