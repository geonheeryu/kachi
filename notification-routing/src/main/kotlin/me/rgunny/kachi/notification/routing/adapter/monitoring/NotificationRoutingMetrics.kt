package me.rgunny.kachi.notification.routing.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.TimeGauge
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationOutcome
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationResult
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * notification-routing runtime metric recorder.
 *
 * application 계층은 Micrometer를 모르게 두고, 어댑터가 use case 결과를 metric으로 변환한다.
 * 값 1로 처음 생긴 counter 시리즈의 첫 건은 Prometheus `increase()`가 세지 못한다.
 */
@Component
class NotificationRoutingMetrics(
    private val registry: MeterRegistry,
) {

    init {
        // counter 시리즈의 0 등록
        RoutingJobKind.entries.forEach { kind ->
            NotificationRoutingMetricContract.Results.ALL.forEach { result -> routingCounter(kind, result) }
            targetCounter(kind)
        }
        dltCounter()
    }

    fun recordRouting(kind: RoutingJobKind, result: RouteNotificationResult, elapsed: Duration) {
        record(kind, routingResult(result), elapsed)
        if (result.outcome == RouteNotificationOutcome.ROUTED) {
            targetCounter(kind).increment(result.targetCount.toDouble())
        }
    }

    fun recordInvalidRoutingMessage(kind: RoutingJobKind, elapsed: Duration) {
        record(kind, NotificationRoutingMetricContract.Results.INVALID, elapsed)
    }

    fun recordRoutingConflict(kind: RoutingJobKind, elapsed: Duration) {
        record(kind, NotificationRoutingMetricContract.Results.CONFLICT, elapsed)
    }

    fun recordRoutingFailure(kind: RoutingJobKind, elapsed: Duration) {
        record(kind, NotificationRoutingMetricContract.Results.FAILED, elapsed)
    }

    /**
     * 요약 생성부터 라우팅 완료까지 걸린 시간을 기록하는 함수.
     *
     * 두 시각은 다른 프로세스의 시계에서 오므로 [delay]가 음수일 수 있다.
     */
    fun recordRoutingDelay(delay: Duration) {
        registry.timer(NotificationRoutingMetricContract.Names.ROUTING_DELAY).record(delay.coerceAtLeast(Duration.ZERO))
    }

    fun recordDlt() {
        dltCounter().increment()
    }

    /**
     * 재시도 중인 이벤트의 나이를 내는 gauge를 등록하는 함수.
     *
     * [age]는 지표를 읽을 때마다 불린다.
     * 재시도 중인 이벤트가 없으면 0을 돌려준다.
     */
    fun registerRetryOldestAge(kind: RoutingJobKind, age: () -> Duration) {
        TimeGauge.builder(NotificationRoutingMetricContract.Names.ROUTING_RETRY_OLDEST_AGE, { age().toMillis() }, TimeUnit.MILLISECONDS)
            .tag(NotificationRoutingMetricContract.Tags.KIND, kind.name)
            .register(registry)
    }

    private fun record(kind: RoutingJobKind, result: String, elapsed: Duration) {
        routingCounter(kind, result).increment()
        registry.timer(
            NotificationRoutingMetricContract.Names.ROUTING_DURATION,
            NotificationRoutingMetricContract.Tags.KIND, kind.name,
            NotificationRoutingMetricContract.Tags.RESULT, result,
        ).record(elapsed)
    }

    private fun routingResult(result: RouteNotificationResult): String {
        return when (result.outcome) {
            RouteNotificationOutcome.ROUTED -> {
                if (result.targetCount == 0) {
                    NotificationRoutingMetricContract.Results.NO_RECIPIENT
                } else {
                    NotificationRoutingMetricContract.Results.ROUTED
                }
            }
            RouteNotificationOutcome.SKIPPED -> NotificationRoutingMetricContract.Results.SKIPPED
        }
    }

    private fun routingCounter(kind: RoutingJobKind, result: String): Counter {
        return registry.counter(
            NotificationRoutingMetricContract.Names.ROUTING,
            NotificationRoutingMetricContract.Tags.KIND, kind.name,
            NotificationRoutingMetricContract.Tags.RESULT, result,
        )
    }

    private fun targetCounter(kind: RoutingJobKind): Counter {
        return registry.counter(
            NotificationRoutingMetricContract.Names.ROUTING_TARGET,
            NotificationRoutingMetricContract.Tags.KIND, kind.name,
        )
    }

    private fun dltCounter(): Counter = registry.counter(NotificationRoutingMetricContract.Names.ROUTING_DLT)
}
