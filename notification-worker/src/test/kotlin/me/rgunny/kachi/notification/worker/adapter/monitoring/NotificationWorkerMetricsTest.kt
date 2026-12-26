package me.rgunny.kachi.notification.worker.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.DispatchFailureClassification
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.DispatchNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.DispatchNotificationResult
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.NotificationArrival
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.RecoverStaleProcessingDispatchResult
import me.rgunny.kachi.notification.application.port.outbound.recipient.model.AvailableRecipient
import me.rgunny.kachi.notification.application.port.outbound.recipient.model.RecipientUnavailableReason
import me.rgunny.kachi.notification.application.port.outbound.recipient.model.UnavailableRecipient
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.domain.retry.RetryFailure
import me.rgunny.kachi.notification.domain.retry.RetryFailureCode
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@DisplayName("NotificationWorkerMetrics")
class NotificationWorkerMetricsTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = NotificationWorkerMetrics(registry)

    @Test
    @DisplayName("dispatch 결과와 adapter 실패를 고정된 태그 집합으로 기록한다")
    fun recordDispatchResults() {
        metrics.recordDispatch(command(), dispatchResult(NotificationStatus.SENT), ELAPSED)
        metrics.recordDispatch(command(), dispatchResult(NotificationStatus.RETRY_WAIT), ELAPSED)
        metrics.recordDispatch(command(), dispatchResult(NotificationStatus.DEAD), ELAPSED)
        metrics.recordDispatch(command(), dispatchResult(NotificationStatus.SUPPRESSED), ELAPSED)
        metrics.recordDispatch(command(), dispatchResult(NotificationStatus.OUTCOME_UNKNOWN), ELAPSED)
        metrics.recordDispatch(command(), dispatchResult(NotificationStatus.SENT, duplicated = true), ELAPSED)
        metrics.recordDispatch(command(), dispatchResult(NotificationStatus.REQUESTED), ELAPSED)
        metrics.recordInvalidDispatchPayload(ELAPSED)
        metrics.recordDispatchNotReady(command(), ELAPSED)
        metrics.recordDispatchFailure(command(), ELAPSED)

        listOf("sent", "retry_wait", "dead", "suppressed", "outcome_unknown", "duplicated").forEach { result ->
            assertCounter(
                NotificationWorkerMetricContract.Names.DISPATCH,
                1.0,
                "channel", "SLACK",
                "status", if (result == "duplicated") "SENT" else result.uppercase(),
                "classification", "NONE",
                "result", result,
            )
        }
        assertCounter(
            NotificationWorkerMetricContract.Names.DISPATCH,
            1.0,
            "channel", "UNKNOWN",
            "status", "UNKNOWN",
            "classification", "NONE",
            "result", "invalid_payload",
        )
        listOf("not_ready", "failed").forEach { result ->
            assertCounter(
                NotificationWorkerMetricContract.Names.DISPATCH,
                1.0,
                "channel", "SLACK",
                "status", "UNKNOWN",
                "classification", "NONE",
                "result", result,
            )
        }
        assertCounter(
            NotificationWorkerMetricContract.Names.DISPATCH,
            1.0,
            "channel", "SLACK",
            "status", "REQUESTED",
            "classification", "NONE",
            "result", "unexpected_status",
        )
        assertTagKeys(
            NotificationWorkerMetricContract.Names.DISPATCH,
            setOf("channel", "status", "classification", "result"),
        )
        assertTagKeys(
            NotificationWorkerMetricContract.Names.DISPATCH_DURATION,
            setOf("channel", "result"),
        )
    }

    @Test
    @DisplayName("sender 결과와 failure category를 channel 기준으로 기록한다")
    fun recordSenderResults() {
        metrics.recordSender(NotificationChannel.SLACK, SendNotificationResult.Success(), ELAPSED)
        metrics.recordSender(
            NotificationChannel.SLACK,
            SendNotificationResult.RateLimited(RetryFailure.of(RetryFailureCode.VENDOR_RATE_LIMITED)),
            ELAPSED,
        )
        metrics.recordSender(
            NotificationChannel.SLACK,
            SendNotificationResult.TransientFailure(RetryFailure.of(RetryFailureCode.VENDOR_TIMEOUT)),
            ELAPSED,
        )
        metrics.recordSender(
            NotificationChannel.SLACK,
            SendNotificationResult.PermanentFailure(RetryFailure.of(RetryFailureCode.INVALID_RECIPIENT)),
            ELAPSED,
        )
        metrics.recordSender(
            NotificationChannel.SLACK,
            SendNotificationResult.OutcomeUnknown(RetryFailure.of(RetryFailureCode.VENDOR_OUTCOME_UNKNOWN)),
            ELAPSED,
        )
        metrics.recordSenderUnexpected(NotificationChannel.SLACK, ELAPSED)

        mapOf(
            "success" to "NONE",
            "rate_limited" to "RATE_LIMITED",
            "transient_failure" to "TIMEOUT",
            "permanent_failure" to "VALIDATION_ERROR",
            "outcome_unknown" to "OUTCOME_UNKNOWN",
            "unexpected" to "UNKNOWN",
        ).forEach { (result, category) ->
            assertCounter(
                NotificationWorkerMetricContract.Names.SENDER,
                1.0,
                "channel", "SLACK",
                "result", result,
                "failure_category", category,
            )
        }
        assertTagKeys(
            NotificationWorkerMetricContract.Names.SENDER,
            setOf("channel", "result", "failure_category"),
        )
        assertTagKeys(
            NotificationWorkerMetricContract.Names.SENDER_DURATION,
            setOf("channel", "result"),
        )
    }

    @Test
    @DisplayName("수신 주소 조회 결과를 channel·result·source 태그로 기록한다")
    fun recordRecipientResolveResults() {
        val available = AvailableRecipient("https://hooks.slack.test/services/resolved")
        val unavailable = UnavailableRecipient(RecipientUnavailableReason.REVOKED)
        metrics.recordRecipientResolved(NotificationChannel.SLACK, available, RecipientResolveSource.CACHE)
        metrics.recordRecipientResolved(NotificationChannel.SLACK, unavailable, RecipientResolveSource.CACHE)
        metrics.recordRecipientResolveFailed(NotificationChannel.SLACK, RecipientResolveSource.CACHE)
        metrics.recordRecipientResolved(NotificationChannel.SLACK, available, RecipientResolveSource.USER_SERVICE)
        metrics.recordRecipientResolved(NotificationChannel.SLACK, unavailable, RecipientResolveSource.USER_SERVICE)
        metrics.recordRecipientResolveFailed(NotificationChannel.SLACK, RecipientResolveSource.USER_SERVICE)

        listOf("cache", "user_service").forEach { source ->
            listOf("available", "unavailable", "failed").forEach { result ->
                assertCounter(
                    NotificationWorkerMetricContract.Names.RECIPIENT_RESOLVE,
                    1.0,
                    "channel", "SLACK",
                    "result", result,
                    "source", source,
                )
            }
        }
        assertTagKeys(
            NotificationWorkerMetricContract.Names.RECIPIENT_RESOLVE,
            setOf("channel", "result", "source"),
        )
    }

    @Test
    @DisplayName("DLT 영속 성공과 실패를 기록한다")
    fun recordDltResults() {
        metrics.recordDltPersisted()
        metrics.recordDltPersistFailure()

        val name = NotificationWorkerMetricContract.Names.DLT_PERSIST
        assertCounter(name, 1.0, "result", "persisted")
        assertCounter(name, 1.0, "result", "persist_failed")
        assertTagKeys(name, setOf("result"))
    }

    @Test
    @DisplayName("processing recovery tick과 상태별 회수 수량을 기록한다")
    fun recordProcessingRecoveryResults() {
        metrics.recordProcessingRecovery(
            RecoverStaleProcessingDispatchResult(
                staleProcessingFound = 7,
                staleProcessingRecovered = 5,
                recoveredToRetryWait = 3,
                recoveredToDead = 2,
                staleProcessingSkipped = 2,
                recoveryTickCompletedAt = NOW,
            ),
            ELAPSED,
        )
        metrics.recordProcessingRecoveryFailure(ELAPSED)

        assertCounter(
            NotificationWorkerMetricContract.Names.PROCESSING_RECOVERY,
            3.0,
            "result", "retry_wait",
        )
        assertCounter(
            NotificationWorkerMetricContract.Names.PROCESSING_RECOVERY,
            2.0,
            "result", "dead",
        )
        assertCounter(
            NotificationWorkerMetricContract.Names.PROCESSING_RECOVERY,
            2.0,
            "result", "skipped",
        )
        assertTagKeys(NotificationWorkerMetricContract.Names.PROCESSING_RECOVERY, setOf("result"))
        assertTagKeys(NotificationWorkerMetricContract.Names.PROCESSING_RECOVERY_DURATION, setOf("result"))
    }

    @Test
    @DisplayName("도착한 요약 알림은 접수와 수집부터 걸린 시간을 채널마다 기록한다")
    fun recordArrivalDelays() {
        metrics.recordDispatch(
            command(),
            sentResult(requestedAt = NOW.minusSeconds(7), earliestCollectedAt = NOW.minusSeconds(3600)),
            ELAPSED,
        )

        assertDelay(NotificationWorkerMetricContract.Names.REQUEST_TO_ARRIVAL_DELAY, count = 1, Duration.ofSeconds(7))
        assertDelay(NotificationWorkerMetricContract.Names.COLLECT_TO_ARRIVAL_DELAY, count = 1, Duration.ofHours(1))
        assertTagKeys(NotificationWorkerMetricContract.Names.REQUEST_TO_ARRIVAL_DELAY, setOf("channel"))
        assertTagKeys(NotificationWorkerMetricContract.Names.COLLECT_TO_ARRIVAL_DELAY, setOf("channel"))
    }

    @Test
    @DisplayName("수집 시각이 없는 알림은 접수부터 걸린 시간만 기록한다")
    fun recordArrivalWithoutCollectedAt() {
        metrics.recordDispatch(
            command(),
            sentResult(requestedAt = NOW.minusSeconds(7), earliestCollectedAt = null),
            ELAPSED,
        )

        assertDelay(NotificationWorkerMetricContract.Names.REQUEST_TO_ARRIVAL_DELAY, count = 1, Duration.ofSeconds(7))
        assertDelay(NotificationWorkerMetricContract.Names.COLLECT_TO_ARRIVAL_DELAY, count = 0, Duration.ZERO)
    }

    @Test
    @DisplayName("도착하지 못한 알림은 걸린 시간을 기록하지 않는다")
    fun skipArrivalDelayWithoutArrival() {
        metrics.recordDispatch(command(), dispatchResult(NotificationStatus.RETRY_WAIT), ELAPSED)
        metrics.recordDispatch(command(), dispatchResult(NotificationStatus.SENT, duplicated = true), ELAPSED)

        assertDelay(NotificationWorkerMetricContract.Names.REQUEST_TO_ARRIVAL_DELAY, count = 0, Duration.ZERO)
        assertDelay(NotificationWorkerMetricContract.Names.COLLECT_TO_ARRIVAL_DELAY, count = 0, Duration.ZERO)
    }

    @Test
    @DisplayName("시계가 어긋나 음수가 된 시간은 0으로 기록한다")
    fun recordNegativeDelayAsZero() {
        metrics.recordDispatch(
            command(),
            sentResult(requestedAt = NOW.plusSeconds(2), earliestCollectedAt = NOW.plusSeconds(1)),
            ELAPSED,
        )

        assertDelay(NotificationWorkerMetricContract.Names.REQUEST_TO_ARRIVAL_DELAY, count = 1, Duration.ZERO)
        assertDelay(NotificationWorkerMetricContract.Names.COLLECT_TO_ARRIVAL_DELAY, count = 1, Duration.ZERO)
    }

    @Test
    @DisplayName("Micrometer 이름을 기존 Prometheus metric 이름으로 노출한다")
    fun exposePrometheusNames() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        val prometheusMetrics = NotificationWorkerMetrics(prometheusRegistry)
        prometheusMetrics.recordDispatch(command(), dispatchResult(NotificationStatus.SENT), ELAPSED)
        prometheusMetrics.recordSender(NotificationChannel.SLACK, SendNotificationResult.Success(), ELAPSED)
        prometheusMetrics.recordDltPersistFailure()
        prometheusMetrics.recordRecipientResolved(
            NotificationChannel.SLACK,
            AvailableRecipient("https://hooks.slack.test/services/resolved"),
            RecipientResolveSource.USER_SERVICE,
        )
        prometheusMetrics.recordProcessingRecovery(
            RecoverStaleProcessingDispatchResult(1, 1, 1, 0, 0, NOW),
            ELAPSED,
        )

        val scrape = prometheusRegistry.scrape()
        listOf(
            "kachi_notification_dispatch_total",
            "kachi_notification_dispatch_duration_seconds_count",
            "kachi_notification_dlt_persist_total",
            "kachi_notification_sender_total",
            "kachi_notification_sender_duration_seconds_count",
            "kachi_notification_processing_recovery_total",
            "kachi_notification_processing_recovery_duration_seconds_count",
            "kachi_notification_recipient_resolve_total",
        ).forEach { prometheusName ->
            assertTrue(scrape.contains(prometheusName), "missing Prometheus metric: $prometheusName")
        }
    }

    @Test
    @DisplayName("생성 직후 장애 알람이 읽는 counter 시리즈 15개를 값 0으로 노출한다")
    fun registerAlertedCountersAtZero() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        NotificationWorkerMetrics(prometheusRegistry)

        val zeroSamples = samples(prometheusRegistry.scrape()).filter { it.contains("_total{") && it.endsWith(" 0.0") }

        assertEquals(15, zeroSamples.size, zeroSamples.joinToString("\n"))
        NotificationChannel.entries.forEach { channel ->
            listOf("dead" to "DEAD", "outcome_unknown" to "OUTCOME_UNKNOWN").forEach { (result, status) ->
                val expected = "kachi_notification_dispatch_total{channel=\"${channel.name}\"," +
                    "classification=\"NON_RETRYABLE\",result=\"$result\",status=\"$status\"} 0.0"
                assertTrue(zeroSamples.contains(expected), "missing zero sample: $expected")
            }
        }
        listOf(
            "kachi_notification_processing_recovery_total{result=\"dead\"} 0.0",
            "kachi_notification_dlt_persist_total{result=\"persisted\"} 0.0",
            "kachi_notification_dlt_persist_total{result=\"persist_failed\"} 0.0",
        ).forEach { expected ->
            assertTrue(zeroSamples.contains(expected), "missing zero sample: $expected")
        }
    }

    @Test
    @DisplayName("NON_RETRYABLE DEAD 기록은 0으로 등록한 시리즈를 증가시킨다")
    fun recordDeadDispatchOnRegisteredSeries() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        val prometheusMetrics = NotificationWorkerMetrics(prometheusRegistry)

        prometheusMetrics.recordDispatch(
            command(),
            dispatchResult(
                NotificationStatus.DEAD,
                failureClassification = DispatchFailureClassification.NON_RETRYABLE,
            ),
            ELAPSED,
        )

        val slackDeadSamples = samples(prometheusRegistry.scrape()).filter {
            it.startsWith("kachi_notification_dispatch_total{") &&
                it.contains("channel=\"SLACK\"") &&
                it.contains("result=\"dead\"")
        }
        assertEquals(1, slackDeadSamples.size, slackDeadSamples.joinToString("\n"))
        assertTrue(slackDeadSamples.single().endsWith(" 1.0"), slackDeadSamples.single())
    }

    private fun command(): DispatchNotificationCommand {
        return DispatchNotificationCommand(
            notificationId = NotificationId.newId(),
            requestId = "request-1",
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = "hello",
        )
    }

    private fun assertDelay(name: String, count: Long, total: Duration) {
        val timer = registry.get(name).tag("channel", "SLACK").timer()

        assertEquals(count, timer.count())
        assertEquals(total.toMillis().toDouble(), timer.totalTime(TimeUnit.MILLISECONDS))
    }

    private fun sentResult(requestedAt: Instant, earliestCollectedAt: Instant?): DispatchNotificationResult {
        return dispatchResult(NotificationStatus.SENT)
            .copy(arrival = NotificationArrival(requestedAt, earliestCollectedAt, arrivedAt = NOW))
    }

    private fun dispatchResult(
        status: NotificationStatus,
        duplicated: Boolean = false,
        failureClassification: DispatchFailureClassification = DispatchFailureClassification.NONE,
    ): DispatchNotificationResult {
        return DispatchNotificationResult(
            notificationId = NotificationId.newId(),
            status = status,
            duplicated = duplicated,
            dispatchAttempted = !duplicated,
            dispatchCompletedAt = NOW,
            failureClassification = failureClassification,
        )
    }

    private fun assertCounter(name: String, expected: Double, vararg tags: String) {
        assertEquals(expected, registry.get(name).tags(*tags).counter().count())
    }

    private fun samples(scrape: String): List<String> {
        return scrape.lines().filter { it.isNotBlank() && !it.startsWith("#") }
    }

    private fun assertTagKeys(name: String, expected: Set<String>) {
        registry.find(name).meters().forEach { meter ->
            assertEquals(expected, meter.id.tags.map { it.key }.toSet())
        }
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-07-20T00:00:00Z")
        val ELAPSED: Duration = Duration.ofMillis(25)
    }
}
