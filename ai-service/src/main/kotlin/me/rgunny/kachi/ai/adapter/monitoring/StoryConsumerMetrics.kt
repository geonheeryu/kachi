package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.TimeGauge
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.springframework.stereotype.Component

/**
 * story 이벤트 소비의 지연을 [AiMetricContract]대로 내는 recorder.
 */
@Component
class StoryConsumerMetrics(
    private val registry: MeterRegistry
) {

    /**
     * [topic]에서 재시도 중인 레코드의 나이를 내는 gauge를 등록하는 함수.
     *
     * [age]는 지표를 읽을 때마다 불리고, 재시도 중인 레코드가 없으면 0을 돌려준다.
     */
    fun registerRetryOldestAge(topic: String, age: () -> Duration) {
        TimeGauge.builder(AiMetricContract.STORY_CONSUMER_RETRY_OLDEST_AGE, { age().toMillis() }, TimeUnit.MILLISECONDS)
            .tag(AiMetricContract.TAG_TOPIC, topic)
            .register(registry)
    }
}
