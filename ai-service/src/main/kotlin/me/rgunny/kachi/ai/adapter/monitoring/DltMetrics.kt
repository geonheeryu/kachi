package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.stereotype.Component

/**
 * DLT로 보낸 story 이벤트를 [AiMetricContract]대로 세는 recorder.
 */
@Component
class DltMetrics(
    registry: MeterRegistry
) {
    private val counter: Counter = registry.counter(AiMetricContract.DLT)

    fun recordDlt() {
        counter.increment()
    }
}
