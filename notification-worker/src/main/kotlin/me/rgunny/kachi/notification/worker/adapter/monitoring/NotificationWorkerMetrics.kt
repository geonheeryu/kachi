package me.rgunny.kachi.notification.worker.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.DispatchFailureClassification
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.DispatchNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.DispatchNotificationResult
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.NotificationArrival
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.RecoverStaleProcessingDispatchResult
import me.rgunny.kachi.notification.application.port.outbound.recipient.model.AvailableRecipient
import me.rgunny.kachi.notification.application.port.outbound.recipient.model.ResolvedRecipient
import me.rgunny.kachi.notification.application.port.outbound.recipient.model.UnavailableRecipient
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationStatus
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

/**
 * notification-worker runtime metric recorder.
 *
 * 값 1로 처음 생긴 counter 시리즈의 첫 건은 Prometheus `increase()`가 세지 못한다.
 */
@Component
class NotificationWorkerMetrics(
    private val registry: MeterRegistry,
) {

    init {
        // 장애 알람이 읽는 counter 시리즈의 0 등록 (core의 발송 DEAD와 OUTCOME_UNKNOWN 분류는 NON_RETRYABLE 하나)
        NotificationChannel.entries.forEach { channel ->
            dispatchCounter(
                channel = channel.name,
                status = NotificationStatus.DEAD.name,
                classification = DispatchFailureClassification.NON_RETRYABLE.name,
                result = NotificationWorkerMetricContract.Results.Dispatch.DEAD,
            )
            dispatchCounter(
                channel = channel.name,
                status = NotificationStatus.OUTCOME_UNKNOWN.name,
                classification = DispatchFailureClassification.NON_RETRYABLE.name,
                result = NotificationWorkerMetricContract.Results.Dispatch.OUTCOME_UNKNOWN,
            )
        }
        NotificationChannel.entries.forEach { channel ->
            arrivalTimer(NotificationWorkerMetricContract.Names.REQUEST_TO_ARRIVAL_DELAY, channel)
            arrivalTimer(NotificationWorkerMetricContract.Names.COLLECT_TO_ARRIVAL_DELAY, channel)
        }
        processingRecoveryCounter(NotificationWorkerMetricContract.Results.ProcessingRecovery.DEAD)
        dltPersistCounter(NotificationWorkerMetricContract.Results.Dlt.PERSISTED)
        dltPersistCounter(NotificationWorkerMetricContract.Results.Dlt.PERSIST_FAILED)
    }

    fun recordDispatch(
        command: DispatchNotificationCommand,
        result: DispatchNotificationResult,
        elapsed: Duration,
    ) {
        val metricResult = dispatchResult(result)
        dispatchCounter(
            channel = command.channel.name,
            status = result.status.name,
            classification = result.failureClassification.name,
            result = metricResult,
        ).increment()
        registry.timer(
            NotificationWorkerMetricContract.Names.DISPATCH_DURATION,
            NotificationWorkerMetricContract.Tags.CHANNEL, command.channel.name,
            NotificationWorkerMetricContract.Tags.RESULT, metricResult,
        ).record(elapsed)
        result.arrival?.let { recordArrival(command.channel, it) }
    }

    private fun recordArrival(channel: NotificationChannel, arrival: NotificationArrival) {
        arrivalTimer(NotificationWorkerMetricContract.Names.REQUEST_TO_ARRIVAL_DELAY, channel)
            .record(delayBetween(arrival.requestedAt, arrival.arrivedAt))
        arrival.earliestCollectedAt?.let { collectedAt ->
            arrivalTimer(NotificationWorkerMetricContract.Names.COLLECT_TO_ARRIVAL_DELAY, channel)
                .record(delayBetween(collectedAt, arrival.arrivedAt))
        }
    }

    fun recordInvalidDispatchPayload(elapsed: Duration) {
        recordDispatchFailure(null, NotificationWorkerMetricContract.Results.Dispatch.INVALID_PAYLOAD, elapsed)
    }

    fun recordDispatchNotReady(command: DispatchNotificationCommand, elapsed: Duration) {
        recordDispatchFailure(command, NotificationWorkerMetricContract.Results.Dispatch.NOT_READY, elapsed)
    }

    fun recordDispatchFailure(
        command: DispatchNotificationCommand,
        elapsed: Duration,
    ) {
        recordDispatchFailure(command, NotificationWorkerMetricContract.Results.Dispatch.FAILED, elapsed)
    }

    private fun recordDispatchFailure(
        command: DispatchNotificationCommand?,
        result: String,
        elapsed: Duration,
    ) {
        // 시계열 schema 유지용 고정 tag 값 (core 결과가 없어 상태와 분류를 알 수 없음)
        dispatchCounter(
            channel = command?.channel?.name ?: NotificationWorkerMetricContract.TagValues.UNKNOWN,
            status = NotificationWorkerMetricContract.TagValues.UNKNOWN,
            classification = DispatchFailureClassification.NONE.name,
            result = result,
        ).increment()
        registry.timer(
            NotificationWorkerMetricContract.Names.DISPATCH_DURATION,
            NotificationWorkerMetricContract.Tags.CHANNEL,
            command?.channel?.name ?: NotificationWorkerMetricContract.TagValues.UNKNOWN,
            NotificationWorkerMetricContract.Tags.RESULT, result,
        ).record(elapsed)
    }

    fun recordDltPersisted() {
        dltPersistCounter(NotificationWorkerMetricContract.Results.Dlt.PERSISTED).increment()
    }

    fun recordDltPersistFailure() {
        dltPersistCounter(NotificationWorkerMetricContract.Results.Dlt.PERSIST_FAILED).increment()
    }

    fun recordSender(
        channel: NotificationChannel,
        result: SendNotificationResult,
        elapsed: Duration,
    ) {
        val metricResult = senderResult(result)
        // 상세 외부 에러 코드는 tag로 쓰지 않는다.
        // cardinality가 제한된 core FailureCategory만 운영 분류로 사용한다.
        val failureCategory = when (result) {
            is SendNotificationResult.Success -> NotificationWorkerMetricContract.TagValues.NONE
            is SendNotificationResult.RateLimited -> result.failure.category.name
            is SendNotificationResult.TransientFailure -> result.failure.category.name
            is SendNotificationResult.PermanentFailure -> result.failure.category.name
            is SendNotificationResult.OutcomeUnknown -> result.failure.category.name
        }

        registry.counter(
            NotificationWorkerMetricContract.Names.SENDER,
            NotificationWorkerMetricContract.Tags.CHANNEL, channel.name,
            NotificationWorkerMetricContract.Tags.RESULT, metricResult,
            NotificationWorkerMetricContract.Tags.FAILURE_CATEGORY, failureCategory,
        ).increment()
        registry.timer(
            NotificationWorkerMetricContract.Names.SENDER_DURATION,
            NotificationWorkerMetricContract.Tags.CHANNEL, channel.name,
            NotificationWorkerMetricContract.Tags.RESULT, metricResult,
        ).record(elapsed)
    }

    fun recordSenderUnexpected(
        channel: NotificationChannel,
        elapsed: Duration,
    ) {
        registry.counter(
            NotificationWorkerMetricContract.Names.SENDER,
            NotificationWorkerMetricContract.Tags.CHANNEL, channel.name,
            NotificationWorkerMetricContract.Tags.RESULT,
            NotificationWorkerMetricContract.Results.Sender.UNEXPECTED,
            NotificationWorkerMetricContract.Tags.FAILURE_CATEGORY,
            NotificationWorkerMetricContract.TagValues.UNKNOWN,
        ).increment()
        registry.timer(
            NotificationWorkerMetricContract.Names.SENDER_DURATION,
            NotificationWorkerMetricContract.Tags.CHANNEL, channel.name,
            NotificationWorkerMetricContract.Tags.RESULT,
            NotificationWorkerMetricContract.Results.Sender.UNEXPECTED,
        ).record(elapsed)
    }

    fun recordRecipientResolved(
        channel: NotificationChannel,
        resolved: ResolvedRecipient,
        source: RecipientResolveSource,
    ) {
        // 수신자 id·주소·사유는 시계열을 늘리거나 주소를 노출하므로 tag로 쓰지 않는다.
        val metricResult = when (resolved) {
            is AvailableRecipient -> NotificationWorkerMetricContract.Results.RecipientResolve.AVAILABLE
            is UnavailableRecipient -> NotificationWorkerMetricContract.Results.RecipientResolve.UNAVAILABLE
        }
        recordRecipientResolve(channel, metricResult, source)
    }

    fun recordRecipientResolveFailed(
        channel: NotificationChannel,
        source: RecipientResolveSource,
    ) {
        recordRecipientResolve(channel, NotificationWorkerMetricContract.Results.RecipientResolve.FAILED, source)
    }

    private fun recordRecipientResolve(
        channel: NotificationChannel,
        result: String,
        source: RecipientResolveSource,
    ) {
        registry.counter(
            NotificationWorkerMetricContract.Names.RECIPIENT_RESOLVE,
            NotificationWorkerMetricContract.Tags.CHANNEL, channel.name,
            NotificationWorkerMetricContract.Tags.RESULT, result,
            NotificationWorkerMetricContract.Tags.SOURCE, recipientResolveSource(source),
        ).increment()
    }

    fun recordProcessingRecovery(result: RecoverStaleProcessingDispatchResult, elapsed: Duration) {
        // Timer count는 회수 tick 횟수, Counter는 결과별 알림 수
        registry.timer(
            NotificationWorkerMetricContract.Names.PROCESSING_RECOVERY_DURATION,
            NotificationWorkerMetricContract.Tags.RESULT,
            NotificationWorkerMetricContract.Results.ProcessingRecoveryTick.COMPLETED,
        ).record(elapsed)

        if (result.recoveredToRetryWait > 0) {
            processingRecoveryCounter(NotificationWorkerMetricContract.Results.ProcessingRecovery.RETRY_WAIT)
                .increment(result.recoveredToRetryWait.toDouble())
        }
        if (result.recoveredToDead > 0) {
            processingRecoveryCounter(NotificationWorkerMetricContract.Results.ProcessingRecovery.DEAD)
                .increment(result.recoveredToDead.toDouble())
        }
        if (result.staleProcessingSkipped > 0) {
            processingRecoveryCounter(NotificationWorkerMetricContract.Results.ProcessingRecovery.SKIPPED)
                .increment(result.staleProcessingSkipped.toDouble())
        }
    }

    fun recordProcessingRecoveryFailure(elapsed: Duration) {
        registry.timer(
            NotificationWorkerMetricContract.Names.PROCESSING_RECOVERY_DURATION,
            NotificationWorkerMetricContract.Tags.RESULT,
            NotificationWorkerMetricContract.Results.ProcessingRecoveryTick.FAILED,
        ).record(elapsed)
    }

    private fun dispatchResult(result: DispatchNotificationResult): String {
        // 중복 consume은 저장된 최종 status와 무관하게
        // 이번 호출에서 dispatch하지 않은 결과가 우선한다.
        if (result.duplicated) {
            return NotificationWorkerMetricContract.Results.Dispatch.DUPLICATED
        }
        return when (result.status) {
            NotificationStatus.SENT -> NotificationWorkerMetricContract.Results.Dispatch.SENT
            NotificationStatus.RETRY_WAIT -> NotificationWorkerMetricContract.Results.Dispatch.RETRY_WAIT
            NotificationStatus.DEAD -> NotificationWorkerMetricContract.Results.Dispatch.DEAD
            NotificationStatus.SUPPRESSED -> NotificationWorkerMetricContract.Results.Dispatch.SUPPRESSED
            NotificationStatus.OUTCOME_UNKNOWN -> NotificationWorkerMetricContract.Results.Dispatch.OUTCOME_UNKNOWN
            // 현재 core 불변식 밖의 상태를 숨기지 않고 운영 이상 신호로 남긴다.
            else -> NotificationWorkerMetricContract.Results.Dispatch.UNEXPECTED_STATUS
        }
    }

    private fun recipientResolveSource(source: RecipientResolveSource): String {
        return when (source) {
            RecipientResolveSource.CACHE -> NotificationWorkerMetricContract.Sources.RecipientResolve.CACHE
            RecipientResolveSource.USER_SERVICE -> {
                NotificationWorkerMetricContract.Sources.RecipientResolve.USER_SERVICE
            }
        }
    }

    private fun senderResult(result: SendNotificationResult): String {
        return when (result) {
            is SendNotificationResult.Success -> NotificationWorkerMetricContract.Results.Sender.SUCCESS
            is SendNotificationResult.RateLimited -> NotificationWorkerMetricContract.Results.Sender.RATE_LIMITED
            is SendNotificationResult.TransientFailure -> {
                NotificationWorkerMetricContract.Results.Sender.TRANSIENT_FAILURE
            }
            is SendNotificationResult.PermanentFailure -> {
                NotificationWorkerMetricContract.Results.Sender.PERMANENT_FAILURE
            }
            is SendNotificationResult.OutcomeUnknown -> {
                NotificationWorkerMetricContract.Results.Sender.OUTCOME_UNKNOWN
            }
        }
    }

    /**
     * 앞 단계의 시각부터 도착까지 걸린 시간을 구하는 함수.
     *
     * 두 시각은 다른 프로세스의 시계에서 오므로 차이가 음수일 수 있다.
     */
    private fun delayBetween(from: Instant, arrivedAt: Instant): Duration {
        return Duration.between(from, arrivedAt).coerceAtLeast(Duration.ZERO)
    }

    private fun arrivalTimer(name: String, channel: NotificationChannel): Timer {
        return registry.timer(name, NotificationWorkerMetricContract.Tags.CHANNEL, channel.name)
    }

    private fun dispatchCounter(
        channel: String,
        status: String,
        classification: String,
        result: String,
    ): Counter {
        return registry.counter(
            NotificationWorkerMetricContract.Names.DISPATCH,
            NotificationWorkerMetricContract.Tags.CHANNEL, channel,
            NotificationWorkerMetricContract.Tags.STATUS, status,
            NotificationWorkerMetricContract.Tags.CLASSIFICATION, classification,
            NotificationWorkerMetricContract.Tags.RESULT, result,
        )
    }

    private fun processingRecoveryCounter(result: String): Counter {
        return registry.counter(
            NotificationWorkerMetricContract.Names.PROCESSING_RECOVERY,
            NotificationWorkerMetricContract.Tags.RESULT, result,
        )
    }

    private fun dltPersistCounter(result: String): Counter {
        return registry.counter(
            NotificationWorkerMetricContract.Names.DLT_PERSIST,
            NotificationWorkerMetricContract.Tags.RESULT, result,
        )
    }
}
