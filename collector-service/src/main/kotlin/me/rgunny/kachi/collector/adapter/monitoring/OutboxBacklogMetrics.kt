package me.rgunny.kachi.collector.adapter.monitoring

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.CollectorOutboxBacklog
import org.springframework.stereotype.Component

/**
 * outbox 발행 대기의 마지막 측정값을 [CollectorMetricContract]대로 내는 gauge recorder.
 */
@Component
class OutboxBacklogMetrics(
    private val registry: MeterRegistry,
    private val clock: Clock
) {
    private val lastBacklog = AtomicReference<CollectorOutboxBacklog>()

    fun record(backlog: CollectorOutboxBacklog) {
        val firstMeasurement = lastBacklog.getAndSet(backlog) == null
        if (firstMeasurement) {
            registerGauges()
        }
    }

    private fun registerGauges() {
        registerSeconds(CollectorMetricContract.OUTBOX_PENDING_OLDEST_AGE) { ageSeconds(it.oldestPendingAt) }
        registerSeconds(CollectorMetricContract.OUTBOX_BACKLOG_LAST_SUCCESS_TIMESTAMP) {
            it.measuredAt.toEpochMilli() / MILLIS_PER_SECOND
        }
        Gauge.builder(CollectorMetricContract.OUTBOX_DEAD_COUNT) { lastBacklog.get().deadCount }
            .register(registry)
    }

    private fun registerSeconds(name: String, value: (CollectorOutboxBacklog) -> Double) {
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
