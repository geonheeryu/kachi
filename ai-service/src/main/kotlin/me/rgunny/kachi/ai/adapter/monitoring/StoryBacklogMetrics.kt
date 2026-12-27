package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import me.rgunny.kachi.ai.application.port.inbound.backlog.model.StoryBacklog
import org.springframework.stereotype.Component

/**
 * 요약을 기다리는 story와 격리된 story의 마지막 측정값을 [AiMetricContract]대로 내는 gauge recorder.
 *
 * 0은 대상이 없다는 뜻이므로 측정에 성공하기 전에는 값을 내지 않는다(ADR 056).
 */
@Component
class StoryBacklogMetrics(
    private val registry: MeterRegistry,
    private val clock: Clock
) {
    private val lastBacklog = AtomicReference<StoryBacklog>()

    fun record(backlog: StoryBacklog) {
        val firstMeasurement = lastBacklog.getAndSet(backlog) == null
        if (firstMeasurement) {
            registerGauges()
        }
    }

    private fun registerGauges() {
        registerSeconds(AiMetricContract.STORY_PENDING_OLDEST_AGE) { ageSeconds(it.oldestPendingAt) }
        registerSeconds(AiMetricContract.STORY_QUARANTINE_OLDEST_AGE) { ageSeconds(it.oldestQuarantinedAt) }
        registerSeconds(AiMetricContract.STORY_BACKLOG_LAST_SUCCESS_TIMESTAMP) {
            it.measuredAt.toEpochMilli() / MILLIS_PER_SECOND
        }
        Gauge.builder(AiMetricContract.STORY_QUARANTINE_COUNT) { lastBacklog.get().quarantinedCount }
            .register(registry)
    }

    private fun registerSeconds(name: String, value: (StoryBacklog) -> Double) {
        Gauge.builder(name) { value(lastBacklog.get()) }
            .baseUnit(BASE_UNIT_SECONDS)
            .register(registry)
    }

    private fun ageSeconds(since: Instant?): Double {
        if (since == null) {
            return 0.0
        }

        return Duration.between(since, clock.instant()).toMillis().coerceAtLeast(0) / MILLIS_PER_SECOND
    }

    private companion object {
        const val BASE_UNIT_SECONDS = "seconds"
        const val MILLIS_PER_SECOND = 1_000.0
    }
}
