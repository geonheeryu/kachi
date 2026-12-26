package me.rgunny.kachi.notification.service.adapter.monitoring

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxBacklog
import org.springframework.stereotype.Component

/**
 * outbox 발행 대기의 마지막 측정값을 [NotificationServiceMetricContract]대로 내는 gauge recorder.
 *
 * 값이 0이면 밀린 행이 없다는 뜻이라, 첫 측정이 성공하기 전에는 gauge를 등록하지 않는다(ADR 056).
 */
@Component
class OutboxBacklogMetrics(
    private val registry: MeterRegistry,
    private val clock: Clock,
) {
    private val lastBacklog = AtomicReference<NotificationOutboxBacklog>()

    fun record(backlog: NotificationOutboxBacklog) {
        val firstMeasurement = lastBacklog.getAndSet(backlog) == null
        if (firstMeasurement) {
            registerGauges()
        }
    }

    private fun registerGauges() {
        registerSeconds(NotificationServiceMetricContract.Names.OUTBOX_PENDING_OLDEST_AGE) { ageSeconds(it.oldestPendingAt) }
        registerSeconds(NotificationServiceMetricContract.Names.OUTBOX_BACKLOG_LAST_SUCCESS_TIMESTAMP) {
            it.measuredAt.toEpochMilli() / MILLIS_PER_SECOND
        }
        Gauge.builder(NotificationServiceMetricContract.Names.OUTBOX_DEAD_COUNT) { lastBacklog.get().deadCount }
            .register(registry)
    }

    private fun registerSeconds(name: String, value: (NotificationOutboxBacklog) -> Double) {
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
