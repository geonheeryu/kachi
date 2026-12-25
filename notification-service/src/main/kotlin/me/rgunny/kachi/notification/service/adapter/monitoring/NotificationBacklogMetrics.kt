package me.rgunny.kachi.notification.service.adapter.monitoring

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import me.rgunny.kachi.notification.application.port.inbound.monitoring.model.NotificationBacklog
import me.rgunny.kachi.notification.application.port.inbound.monitoring.model.NotificationStatusBacklog
import me.rgunny.kachi.notification.domain.NotificationStatus
import org.springframework.stereotype.Component

/**
 * 알림 밀림의 마지막 측정값을 [NotificationServiceMetricContract]대로 내는 gauge recorder.
 *
 * 값이 0이면 밀린 알림이 없다는 뜻이라, 첫 측정이 성공하기 전에는 gauge를 등록하지 않는다(ADR 056).
 */
@Component
class NotificationBacklogMetrics(
    private val registry: MeterRegistry,
    private val clock: Clock,
) {
    private val lastBacklog = AtomicReference<NotificationBacklog>()

    fun record(backlog: NotificationBacklog) {
        val firstMeasurement = lastBacklog.getAndSet(backlog) == null
        if (firstMeasurement) {
            registerGauges(backlog.inProgress.keys)
        }
    }

    private fun registerGauges(statuses: Set<NotificationStatus>) {
        statuses.forEach { status ->
            Gauge.builder(NotificationServiceMetricContract.Names.IN_PROGRESS_COUNT) { backlogOf(status).count }
                .tag(NotificationServiceMetricContract.Tags.STATUS, status.name)
                .register(registry)
            Gauge.builder(NotificationServiceMetricContract.Names.IN_PROGRESS_OLDEST_AGE) {
                ageSeconds(backlogOf(status).oldestSince)
            }
                .tag(NotificationServiceMetricContract.Tags.STATUS, status.name)
                .baseUnit(BASE_UNIT_SECONDS)
                .register(registry)
        }
        Gauge.builder(NotificationServiceMetricContract.Names.DEAD_COUNT) { lastBacklog.get().deadCount }
            .register(registry)
        Gauge.builder(NotificationServiceMetricContract.Names.BACKLOG_LAST_SUCCESS_TIMESTAMP) {
            lastBacklog.get().measuredAt.toEpochMilli() / MILLIS_PER_SECOND
        }
            .baseUnit(BASE_UNIT_SECONDS)
            .register(registry)
    }

    private fun backlogOf(status: NotificationStatus): NotificationStatusBacklog {
        return lastBacklog.get().inProgress.getValue(status)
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
