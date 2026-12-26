package me.rgunny.kachi.notification.application.service

import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.DispatchFailureClassification
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.DispatchNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.NotificationArrival
import me.rgunny.kachi.notification.application.port.outbound.recipient.model.RecipientUnavailableReason
import me.rgunny.kachi.notification.application.port.outbound.recipient.model.UnavailableRecipient
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.exception.dispatch.DispatchNotReadyException
import me.rgunny.kachi.notification.exception.recipient.RecipientResolveException
import me.rgunny.kachi.notification.exception.sender.NonRetryableSendException
import me.rgunny.kachi.notification.exception.sender.NotificationSenderNotFoundException
import me.rgunny.kachi.notification.exception.sender.RetryableSendException
import me.rgunny.kachi.notification.fake.FakeDeduplicationPort
import me.rgunny.kachi.notification.fake.FakeIdempotencyKeyPort
import me.rgunny.kachi.notification.fake.FakeNotificationDispatchPersistencePort
import me.rgunny.kachi.notification.fake.FakeNotificationPersistencePort
import me.rgunny.kachi.notification.fake.FakeRecipientResolverPort
import me.rgunny.kachi.notification.fake.FakeSender
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.CLOCK
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DEDUPE_TTL
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.IDEMPOTENCY_KEY_TTL
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ORIGIN
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUEST_ID
import me.rgunny.kachi.notification.domain.retry.FailureCategory
import me.rgunny.kachi.notification.domain.retry.RetryFailure
import me.rgunny.kachi.notification.domain.retry.RetryFailureCode
import me.rgunny.kachi.notification.domain.retry.RetryPolicy
import me.rgunny.kachi.notification.support.MutableClock
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Clock
import java.time.Duration
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.domain.NotificationOrigin

@DisplayName("DispatchNotificationService")
class DispatchNotificationServiceTest {
    private val now = NOW
    private val clock = CLOCK

    @Test
    @DisplayName("마커가 있고 처리 중인 알림의 dispatch는 현재 상태를 반환하고 sender를 호출하지 않는다")
    fun duplicatedDispatch() = runSuspend {
        val notification = processingNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort(acquireResult = false)
        val sender = FakeSender()
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.PROCESSING, result.status)
        assertTrue(result.duplicated)
        assertFalse(result.dispatchAttempted)
        assertEquals(DispatchFailureClassification.NONE, result.failureClassification)
        assertEquals(0, sender.sendCount)
    }

    @Test
    @DisplayName("중복 dispatch는 수신 주소를 조회하지 않는다")
    fun duplicatedDispatchDoesNotResolveRecipient() = runSuspend {
        val notification = processingNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val resolver = FakeRecipientResolverPort()
        val service = service(persistence, FakeDeduplicationPort(acquireResult = false), FakeIdempotencyKeyPort(), FakeSender(), resolver = resolver)

        service.dispatch(command(notification.id))

        assertEquals(emptyList(), resolver.calls)
    }

    @Test
    @DisplayName("마커가 남은 발송 전 알림은 마커를 풀고 재시도 신호를 낸 뒤 다음 시도가 발송한다")
    fun dispatchUnsentNotificationHeldByMarker() = runSuspend {
        listOf(requestedNotification(), retryWaitNotification()).forEach { notification ->
            val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
            val deduplication = FakeDeduplicationPort()
            deduplication.acquire("notification:dispatch:${notification.id.id}", DEDUPE_TTL)
            val sender = FakeSender()
            val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

            assertFailsWith<DispatchNotReadyException>("from ${notification.status}") {
                service.dispatch(command(notification.id))
            }
            val result = service.dispatch(command(notification.id))

            assertEquals(NotificationStatus.SENT, result.status, "from ${notification.status}")
            assertEquals(1, sender.sendCount)
        }
    }

    @Test
    @DisplayName("앞선 시도가 RETRY_WAIT를 저장하고 마커를 풀기 전이면 claim하지 않고 재시도 신호를 낸다")
    fun doNotClaimWhilePreviousAttemptReleasesMarkers() = runSuspend {
        val notification = retryWaitNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        deduplication.acquire("notification:dispatch:${notification.id.id}", DEDUPE_TTL)
        deduplication.acquire(SENT_GUARD_KEY, IDEMPOTENCY_KEY_TTL)
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), FakeSender())

        assertFailsWith<DispatchNotReadyException> { service.dispatch(command(notification.id)) }

        assertEquals(NotificationStatus.RETRY_WAIT, persistence.findById(notification.id)?.status)
        assertEquals(0, persistence.retryWaitClaimCount)
    }

    @Test
    @DisplayName("claim이 저장소 오류로 실패한 알림은 다음 시도가 발송한다")
    fun dispatchAfterClaimFailure() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also {
            it.put(notification)
            it.claimFailure = IllegalStateException("mongo-down")
        }
        val sender = FakeSender()
        val service = service(persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), sender)

        assertFailsWith<IllegalStateException> { service.dispatch(command(notification.id)) }
        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.SENT, result.status)
        assertEquals(1, sender.sendCount)
    }

    @Test
    @DisplayName("RETRY_WAIT 저장 뒤 dedupe 해제에 실패한 알림은 다음 시도가 발송한다")
    fun dispatchAfterDedupeReleaseFailure() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort().also {
            it.releaseFailures["notification:dispatch:${notification.id.id}"] = IllegalStateException("redis-down")
        }
        val sender = FakeSender()
        val rateLimited = FakeSender(result = SendNotificationResult.RateLimited(rateLimitedFailure()))

        assertFailsWith<IllegalStateException> {
            service(persistence, deduplication, FakeIdempotencyKeyPort(), rateLimited).dispatch(command(notification.id))
        }
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)
        assertFailsWith<DispatchNotReadyException> { service.dispatch(command(notification.id)) }
        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.SENT, result.status)
        assertEquals(1, sender.sendCount)
    }

    @Test
    @DisplayName("RETRY_WAIT 저장 뒤 sent 마커 해제에 실패한 알림은 다시 발송하지 않고 SUPPRESSED로 끝낸다")
    fun suppressAfterSentGuardReleaseFailure() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort().also {
            it.releaseFailures[SENT_GUARD_KEY] = IllegalStateException("redis-down")
        }
        val sender = FakeSender(result = SendNotificationResult.RateLimited(rateLimitedFailure()))
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

        assertFailsWith<IllegalStateException> { service.dispatch(command(notification.id)) }
        assertFailsWith<DispatchNotReadyException> { service.dispatch(command(notification.id)) }
        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.SUPPRESSED, result.status)
        assertEquals(1, sender.sendCount)
    }

    @Test
    @DisplayName("마커가 있고 종착 상태인 알림의 dispatch는 sender를 호출하지 않는다")
    fun terminalNotificationHeldByMarkerIsSkipped() = runSuspend {
        val processing = processingNotification()
        listOf(
            processing.markSent(now),
            processing.markSuppressed(now, "already sent"),
            processing.markFailed(now, "invalid").markDead(now, "invalid"),
            processing.markOutcomeUnknown(now, "vendor outcome unknown"),
        ).forEach { notification ->
            val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
            val sender = FakeSender()
            val service = service(persistence, FakeDeduplicationPort(acquireResult = false), FakeIdempotencyKeyPort(), sender)

            val result = service.dispatch(command(notification.id))

            assertEquals(notification.status, result.status)
            assertTrue(result.duplicated)
            assertEquals(0, sender.sendCount)
        }
    }

    @Test
    @DisplayName("claim에 실패하면 수신 주소를 조회하지 않는다")
    fun claimFailureDoesNotResolveRecipient() = runSuspend {
        val notification = requestedNotification().markProcessing(now.minusSeconds(1), "other-worker")
        val persistence = FakeNotificationPersistencePort().also {
            it.put(notification)
            it.claimRequestedEnabled = false
        }
        val resolver = FakeRecipientResolverPort()
        val service = service(persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), FakeSender(), resolver = resolver)

        val result = service.dispatch(command(notification.id))

        assertTrue(result.duplicated)
        assertEquals(emptyList(), resolver.calls)
    }

    @Test
    @DisplayName("claim한 알림의 recipientId와 channel로 수신 주소를 조회하고 그 주소를 sender에 넘긴다")
    fun resolveRecipientWithClaimedNotification() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val resolver = FakeRecipientResolverPort()
        val sender = FakeSender()
        val service = service(persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), sender, resolver = resolver)

        service.dispatch(command(notification.id))

        assertEquals(listOf(RECIPIENT_ID to NotificationChannel.SLACK), resolver.calls)
        assertEquals(FakeRecipientResolverPort.ADDRESS, sender.commands.single().address)
    }

    @Test
    @DisplayName("수신 주소가 없으면 sender와 idempotency key를 호출하지 않고 SUPPRESSED로 끝낸다")
    fun suppressWhenRecipientUnavailable() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val idempotency = FakeIdempotencyKeyPort()
        val sender = FakeSender()
        val service = service(
            persistence = persistence,
            deduplication = deduplication,
            idempotency = idempotency,
            sender = sender,
            resolver = FakeRecipientResolverPort(result = UnavailableRecipient(RecipientUnavailableReason.REVOKED)),
        )

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.SUPPRESSED, result.status)
        assertFalse(result.duplicated)
        assertFalse(result.dispatchAttempted)
        assertEquals(DispatchFailureClassification.NONE, result.failureClassification)
        assertEquals(null, result.failure)
        assertEquals(0, sender.sendCount)
        assertEquals(0, idempotency.callCount)
        val saved = persistence.saved.last()
        assertEquals(NotificationStatus.SUPPRESSED, saved.status)
        assertEquals("recipient unavailable: REVOKED", saved.failureReason)
        assertEquals(0, saved.dispatchAttempts)
        assertEquals(null, saved.claimedAt)
        assertEquals(null, saved.claimedBy)
        assertTrue(deduplication.releasedKeys.isEmpty())
    }

    @ParameterizedTest
    @EnumSource(RecipientUnavailableReason::class)
    @DisplayName("수신 주소가 없는 모든 사유는 SUPPRESSED로 끝낸다")
    fun suppressForEveryUnavailableReason(reason: RecipientUnavailableReason) = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val service = service(
            persistence = persistence,
            deduplication = FakeDeduplicationPort(),
            idempotency = FakeIdempotencyKeyPort(),
            sender = FakeSender(),
            resolver = FakeRecipientResolverPort(result = UnavailableRecipient(reason)),
        )

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.SUPPRESSED, result.status)
        assertEquals("recipient unavailable: $reason", persistence.saved.last().failureReason)
    }

    @Test
    @DisplayName("SUPPRESSED 저장의 claim 조건이 불일치하면 stale 결과로 종료한다")
    fun suppressStaleFinalize() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val dispatchPersistence = FakeNotificationDispatchPersistencePort(persistence).also {
            it.forceClaimMismatch = true
        }
        val service = service(
            persistence = persistence,
            deduplication = FakeDeduplicationPort(),
            idempotency = FakeIdempotencyKeyPort(),
            sender = FakeSender(),
            dispatchPersistence = dispatchPersistence,
            resolver = FakeRecipientResolverPort(result = UnavailableRecipient(RecipientUnavailableReason.NOT_FOUND)),
        )

        val result = service.dispatch(command(notification.id))

        assertTrue(result.duplicated)
        assertFalse(result.dispatchAttempted)
        assertEquals(DispatchFailureClassification.NONE, result.failureClassification)
        assertEquals(emptyList(), persistence.saved)
    }

    @Test
    @DisplayName("수신 주소 조회가 실패하면 발송 시도 없이 RETRY_WAIT로 완료하고 dedupe를 해제한다")
    fun recipientResolveFailureRetries() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender()
        val service = service(
            persistence = persistence,
            deduplication = deduplication,
            idempotency = FakeIdempotencyKeyPort(),
            sender = sender,
            maxAttempts = 2,
            resolver = FakeRecipientResolverPort(failure = resolveException(RetryFailureCode.RECIPIENT_RESOLVE_FAILED)),
        )

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.RETRY_WAIT, result.status)
        assertFalse(result.dispatchAttempted)
        assertEquals(DispatchFailureClassification.RETRYABLE, result.failureClassification)
        assertEquals(RetryFailureCode.RECIPIENT_RESOLVE_FAILED.code, result.failure?.code)
        assertEquals("recipient resolve failed", persistence.saved.last().failureReason)
        assertEquals(1, persistence.saved.last().dispatchAttempts)
        assertEquals(0, sender.sendCount)
        assertEquals(listOf("notification:dispatch:${notification.id.id}"), deduplication.releasedKeys)
    }

    @Test
    @DisplayName("수신 주소 조회 실패가 재시도 한도에 도달하면 DEAD로 완료한다")
    fun recipientResolveFailureExhausted() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val service = service(
            persistence = persistence,
            deduplication = FakeDeduplicationPort(),
            idempotency = FakeIdempotencyKeyPort(),
            sender = FakeSender(),
            maxAttempts = 1,
            resolver = FakeRecipientResolverPort(failure = resolveException(RetryFailureCode.RECIPIENT_RESOLVE_FAILED)),
        )

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.DEAD, result.status)
        assertEquals(DispatchFailureClassification.NON_RETRYABLE, result.failureClassification)
    }

    @Test
    @DisplayName("수신 주소 조회 지연은 TIMEOUT 분류로 RETRY_WAIT가 된다")
    fun recipientResolveTimeout() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val service = service(
            persistence = persistence,
            deduplication = FakeDeduplicationPort(),
            idempotency = FakeIdempotencyKeyPort(),
            sender = FakeSender(),
            resolver = FakeRecipientResolverPort(failure = resolveException(RetryFailureCode.RECIPIENT_RESOLVE_TIMEOUT)),
        )

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.RETRY_WAIT, result.status)
        assertEquals(FailureCategory.TIMEOUT, result.failure?.category)
    }

    @Test
    @DisplayName("수신 주소 조회 중 예상 밖 예외가 나면 dedupe를 해제하고 예외를 전파한다")
    fun recipientResolveUnexpectedException() {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val service = service(
            persistence = persistence,
            deduplication = deduplication,
            idempotency = FakeIdempotencyKeyPort(),
            sender = FakeSender(),
            resolver = FakeRecipientResolverPort(failure = IllegalStateException("resolver-down")),
        )

        assertFailsWith<IllegalStateException> {
            runSuspend { service.dispatch(command(notification.id)) }
        }

        assertEquals(listOf("notification:dispatch:${notification.id.id}"), deduplication.releasedKeys)
    }

    @Test
    @DisplayName("sent 마커 선점에 실패하면 sender를 부르지 않고 SUPPRESSED(already sent)로 끝낸다")
    fun suppressWhenAlreadySent() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort(acquireResults = mapOf(SENT_GUARD_KEY to false))
        val idempotency = FakeIdempotencyKeyPort()
        val sender = FakeSender()
        val service = service(persistence, deduplication, idempotency, sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.SUPPRESSED, result.status)
        assertFalse(result.dispatchAttempted)
        assertEquals(DispatchFailureClassification.NONE, result.failureClassification)
        assertEquals("already sent", persistence.saved.last().failureReason)
        assertEquals(0, sender.sendCount)
        assertEquals(1, idempotency.callCount)
        assertTrue(deduplication.releasedKeys.isEmpty())
    }

    @Test
    @DisplayName("sent 마커는 idempotency key TTL로 선점하고 SENT 뒤에는 풀지 않는다")
    fun keepSentGuardAfterSent() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), FakeSender())

        service.dispatch(command(notification.id))

        assertEquals(
            listOf("notification:dispatch:${notification.id.id}" to DEDUPE_TTL, SENT_GUARD_KEY to IDEMPOTENCY_KEY_TTL),
            deduplication.acquiredKeys,
        )
        assertTrue(deduplication.releasedKeys.isEmpty())
    }

    @Test
    @DisplayName("RETRY_WAIT로 확정하면 sent 마커도 푼다")
    fun releaseSentGuardOnRetryWait() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender(result = SendNotificationResult.TransientFailure(timeoutFailure()))
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender, maxAttempts = 2)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.RETRY_WAIT, result.status)
        assertEquals(listOf(SENT_GUARD_KEY, "notification:dispatch:${notification.id.id}"), deduplication.releasedKeys)
    }

    @Test
    @DisplayName("DEAD로 확정하면 sent 마커를 풀지 않는다")
    fun keepSentGuardOnDead() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender(result = SendNotificationResult.PermanentFailure(invalidRecipientFailure()))
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.DEAD, result.status)
        assertTrue(deduplication.releasedKeys.isEmpty())
    }

    @Test
    @DisplayName("sender가 결과 불명을 돌려주면 재시도 한도가 남아도 OUTCOME_UNKNOWN으로 끝내고 마커를 풀지 않는다")
    fun endWithoutRetryWhenOutcomeUnknown() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender(result = SendNotificationResult.OutcomeUnknown(outcomeUnknownFailure()))
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender, maxAttempts = 3)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.OUTCOME_UNKNOWN, result.status)
        assertFalse(result.duplicated)
        assertTrue(result.dispatchAttempted)
        assertEquals(DispatchFailureClassification.NON_RETRYABLE, result.failureClassification)
        assertEquals(RetryFailureCode.VENDOR_OUTCOME_UNKNOWN.code, result.failure?.code)
        assertNull(result.arrival)
        assertEquals("vendor outcome unknown", persistence.saved.last().failureReason)
        assertEquals(1, persistence.saved.last().dispatchAttempts)
        assertTrue(deduplication.releasedKeys.isEmpty())
    }

    @Test
    @DisplayName("결과 불명으로 끝낸 알림의 메시지가 다시 오면 sender를 부르지 않는다")
    fun skipRedeliveryAfterOutcomeUnknown() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val sender = FakeSender(result = SendNotificationResult.OutcomeUnknown(outcomeUnknownFailure()))
        val service = service(persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), sender)
        service.dispatch(command(notification.id))

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.OUTCOME_UNKNOWN, result.status)
        assertTrue(result.duplicated)
        assertEquals(1, sender.sendCount)
    }

    @Test
    @DisplayName("sender가 분류하지 못한 예외를 던지면 예외 메시지를 남기지 않고 OUTCOME_UNKNOWN으로 끝낸다")
    fun endAsOutcomeUnknownOnUnclassifiedSenderException() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender(failure = IllegalStateException("https://hooks.slack.test/services/secret"))
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.OUTCOME_UNKNOWN, result.status)
        assertEquals(
            "vendor outcome unknown: java.lang.IllegalStateException",
            persistence.saved.last().failureReason,
        )
        assertTrue(deduplication.releasedKeys.isEmpty())
    }

    @Test
    @DisplayName("sender 호출 중 취소되면 상태를 저장하지 않고 마커를 남긴 채 취소를 전파한다")
    fun propagateCancellationDuringSend() {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender(failure = CancellationException("worker-stopped"))
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

        assertFailsWith<CancellationException> {
            runSuspend { service.dispatch(command(notification.id)) }
        }

        assertEquals(emptyList(), persistence.saved)
        assertTrue(deduplication.releasedKeys.isEmpty())
    }

    @Test
    @DisplayName("채널에 맞는 sender가 없으면 sent 마커를 선점하지 않고 예외를 전파한다")
    fun doNotAcquireSentGuardWithoutSender() {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender(channel = NotificationChannel.DISCORD)
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

        assertFailsWith<NotificationSenderNotFoundException> {
            runSuspend { service.dispatch(command(notification.id)) }
        }

        assertEquals(listOf("notification:dispatch:${notification.id.id}" to DEDUPE_TTL), deduplication.acquiredKeys)
        assertEquals(listOf("notification:dispatch:${notification.id.id}"), deduplication.releasedKeys)
    }

    @Test
    @DisplayName("수신 주소가 없거나 조회에 실패하면 sent 마커를 선점하지 않는다")
    fun doNotAcquireSentGuardBeforeSend() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val service = service(
            persistence = persistence,
            deduplication = deduplication,
            idempotency = FakeIdempotencyKeyPort(),
            sender = FakeSender(),
            resolver = FakeRecipientResolverPort(result = UnavailableRecipient(RecipientUnavailableReason.REVOKED)),
        )

        service.dispatch(command(notification.id))

        assertEquals(listOf("notification:dispatch:${notification.id.id}" to DEDUPE_TTL), deduplication.acquiredKeys)
    }

    @Test
    @DisplayName("REQUESTED 알림 claim 후 발송 성공이면 SENT로 완료한다")
    fun dispatchSuccess() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val sender = FakeSender(result = SendNotificationResult.Success("provider-1"))
        val service = service(persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.SENT, result.status)
        assertFalse(result.duplicated)
        assertTrue(result.dispatchAttempted)
        assertEquals(DispatchFailureClassification.NONE, result.failureClassification)
        assertEquals(NotificationStatus.SENT, persistence.saved.last().status)
        assertEquals(1, persistence.saved.last().dispatchAttempts)
        assertEquals(1, sender.sendCount)
        assertEquals("vendor-key", sender.commands.single().idempotencyKey)
        assertEquals(FakeRecipientResolverPort.ADDRESS, sender.commands.single().address)
    }

    @Test
    @DisplayName("도착한 알림의 결과는 접수와 수집 시각, 채널이 응답한 시각을 갖는다")
    fun arrivalOfSentNotification() = runSuspend {
        val notification = requestedNotification(ORIGIN)
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val movingClock = MutableClock(now)
        val sender = FakeSender(onSend = { movingClock.advance(Duration.ofSeconds(3)) })
        val service = service(
            persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), sender, clock = movingClock,
        )

        val result = service.dispatch(command(notification.id))

        assertEquals(
            NotificationArrival(
                requestedAt = notification.requestedAt,
                earliestCollectedAt = ORIGIN.earliestCollectedAt,
                arrivedAt = now.plusSeconds(3),
            ),
            result.arrival,
        )
    }

    @Test
    @DisplayName("채널이 거절한 알림의 결과에는 도착 시각이 없다")
    fun noArrivalWhenRejected() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val sender = FakeSender(result = SendNotificationResult.PermanentFailure(invalidRecipientFailure()))
        val service = service(persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertNull(result.arrival)
    }

    @Test
    @DisplayName("finalize CAS 조건이 불일치하면 Kafka retry 대상이 아닌 stale 결과로 종료한다")
    fun staleFinalizeDoesNotRetry() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val dispatchPersistence = FakeNotificationDispatchPersistencePort(persistence).also {
            it.forceClaimMismatch = true
        }
        val sender = FakeSender(result = SendNotificationResult.Success("provider-1"))
        val service = service(
            persistence = persistence,
            deduplication = FakeDeduplicationPort(),
            idempotency = FakeIdempotencyKeyPort(),
            sender = sender,
            dispatchPersistence = dispatchPersistence,
        )

        val result = service.dispatch(command(notification.id))

        assertTrue(result.duplicated)
        assertTrue(result.dispatchAttempted)
        assertEquals(DispatchFailureClassification.NONE, result.failureClassification)
        assertNull(result.arrival)
        assertEquals(emptyList(), persistence.saved)
        assertEquals(1, sender.sendCount)
    }

    @Test
    @DisplayName("REQUESTED claim 실패 후 RETRY_WAIT claim에 성공하면 발송한다")
    fun dispatchFromRetryWait() = runSuspend {
        val notification = retryWaitNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val sender = FakeSender(result = SendNotificationResult.Success())
        val service = service(persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.SENT, result.status)
        assertEquals(1, persistence.retryWaitClaimCount)
    }

    @Test
    @DisplayName("REQUESTED claim에 성공하면 RETRY_WAIT claim을 시도하지 않는다")
    fun requestedClaimSkipsRetryWaitClaim() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val sender = FakeSender(result = SendNotificationResult.Success())
        val service = service(persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.SENT, result.status)
        assertEquals(0, persistence.retryWaitClaimCount)
    }

    @Test
    @DisplayName("rate limit과 transient failure는 재시도 가능하면 RETRY_WAIT로 완료하고 dedupe를 해제한다")
    fun retryableFailure() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender(result = SendNotificationResult.RateLimited(rateLimitedFailure()))
        val service = service(
            persistence = persistence,
            deduplication = deduplication,
            idempotency = FakeIdempotencyKeyPort(),
            sender = sender,
            maxAttempts = 2,
        )

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.RETRY_WAIT, result.status)
        assertEquals("vendor rate limited", persistence.saved.last().failureReason)
        assertEquals(DispatchFailureClassification.RETRYABLE, result.failureClassification)
        assertEquals(RetryFailureCode.VENDOR_RATE_LIMITED.code, result.failure?.code)
        assertEquals(1, persistence.saved.last().dispatchAttempts)
        assertEquals(listOf(SENT_GUARD_KEY, "notification:dispatch:${notification.id.id}"), deduplication.releasedKeys)
    }

    @Test
    @DisplayName("재시도 가능한 실패라도 한도에 도달하면 DEAD로 완료하고 dedupe를 유지한다")
    fun retryableFailureExhausted() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender(result = SendNotificationResult.TransientFailure(timeoutFailure()))
        val service = service(
            persistence = persistence,
            deduplication = deduplication,
            idempotency = FakeIdempotencyKeyPort(),
            sender = sender,
            maxAttempts = 1,
        )

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.DEAD, result.status)
        assertEquals("vendor timeout", persistence.saved.last().failureReason)
        assertEquals(DispatchFailureClassification.NON_RETRYABLE, result.failureClassification)
        assertEquals(RetryFailureCode.VENDOR_TIMEOUT.code, result.failure?.code)
        assertTrue(deduplication.releasedKeys.isEmpty())
    }

    @Test
    @DisplayName("permanent failure는 DEAD로 완료한다")
    fun permanentFailure() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val sender = FakeSender(result = SendNotificationResult.PermanentFailure(invalidRecipientFailure()))
        val service = service(persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.DEAD, result.status)
        assertEquals("invalid recipient", persistence.saved.last().failureReason)
        assertEquals(DispatchFailureClassification.NON_RETRYABLE, result.failureClassification)
        assertEquals(RetryFailureCode.INVALID_RECIPIENT.code, result.failure?.code)
    }

    @Test
    @DisplayName("claim에 실패했는데 상태가 여전히 REQUESTED면 dedupe를 해제하고 재시도 신호를 낸다")
    fun requestedNotificationIsNotReady() {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also {
            it.put(notification)
            it.claimRequestedEnabled = false
        }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender()
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

        assertFailsWith<DispatchNotReadyException> {
            runSuspend { service.dispatch(command(notification.id)) }
        }

        assertEquals(listOf("notification:dispatch:${notification.id.id}"), deduplication.releasedKeys)
        assertEquals(0, sender.sendCount)
        assertEquals(emptyList(), persistence.saved)
    }

    @Test
    @DisplayName("claim에 실패했는데 상태가 여전히 RETRY_WAIT면 dedupe를 해제하고 재시도 신호를 낸다")
    fun retryWaitNotificationIsNotReady() {
        val notification = retryWaitNotification()
        val persistence = FakeNotificationPersistencePort().also {
            it.put(notification)
            it.claimRetryWaitEnabled = false
        }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender()
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

        assertFailsWith<DispatchNotReadyException> {
            runSuspend { service.dispatch(command(notification.id)) }
        }

        assertEquals(1, persistence.retryWaitClaimCount)
        assertEquals(listOf("notification:dispatch:${notification.id.id}"), deduplication.releasedKeys)
        assertEquals(0, sender.sendCount)
        assertEquals(emptyList(), persistence.saved)
    }

    @ParameterizedTest
    @EnumSource(value = NotificationStatus::class, names = ["PROCESSING", "SENT", "SUPPRESSED", "DEAD", "OUTCOME_UNKNOWN"])
    @DisplayName("claim에 실패했는데 상태가 처리 중이거나 종착이면 dedupe를 남긴 채 중복으로 끝낸다")
    fun claimMissOnUnclaimableStatusIsDuplicated(status: NotificationStatus) = runSuspend {
        val notification = notificationIn(status)
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender()
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(status, result.status)
        assertTrue(result.duplicated)
        assertFalse(result.dispatchAttempted)
        assertTrue(deduplication.releasedKeys.isEmpty())
        assertEquals(0, sender.sendCount)
        assertEquals(emptyList(), persistence.saved)
    }

    @Test
    @DisplayName("sender가 retryable 예외를 던지면 RETRY_WAIT로 완료한다")
    fun senderRetryableException() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender(
            failure = RetryableSendException(
                notificationId = notification.id,
                channel = NotificationChannel.SLACK,
                failure = timeoutFailure(),
            )
        )
        val service = service(persistence, deduplication, FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.RETRY_WAIT, result.status)
        assertEquals("vendor timeout", persistence.saved.last().failureReason)
        assertEquals(DispatchFailureClassification.RETRYABLE, result.failureClassification)
        assertEquals(listOf(SENT_GUARD_KEY, "notification:dispatch:${notification.id.id}"), deduplication.releasedKeys)
    }

    @Test
    @DisplayName("재시도 가능 실패 저장에 실패하면 dedupe를 해제하지 않는다")
    fun doNotReleaseDedupeWhenRetryableFailureSaveFails() {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also {
            it.put(notification)
            it.saveFailure = IllegalStateException("mongo-down")
        }
        val deduplication = FakeDeduplicationPort()
        val sender = FakeSender(result = SendNotificationResult.RateLimited(rateLimitedFailure()))
        val service = service(
            persistence = persistence,
            deduplication = deduplication,
            idempotency = FakeIdempotencyKeyPort(),
            sender = sender,
            maxAttempts = 2,
        )

        assertFailsWith<IllegalStateException> {
            runSuspend { service.dispatch(command(notification.id)) }
        }

        assertTrue(deduplication.releasedKeys.isEmpty())
    }

    @Test
    @DisplayName("sender가 non-retryable 예외를 던지면 DEAD로 완료한다")
    fun senderNonRetryableException() = runSuspend {
        val notification = requestedNotification()
        val persistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val sender = FakeSender(
            failure = NonRetryableSendException(
                notificationId = notification.id,
                channel = NotificationChannel.SLACK,
                failure = invalidRecipientFailure(),
            )
        )
        val service = service(persistence, FakeDeduplicationPort(), FakeIdempotencyKeyPort(), sender)

        val result = service.dispatch(command(notification.id))

        assertEquals(NotificationStatus.DEAD, result.status)
        assertEquals("invalid recipient", persistence.saved.last().failureReason)
        assertEquals(DispatchFailureClassification.NON_RETRYABLE, result.failureClassification)
    }

    private fun service(
        persistence: FakeNotificationPersistencePort,
        deduplication: FakeDeduplicationPort,
        idempotency: FakeIdempotencyKeyPort,
        sender: FakeSender,
        maxAttempts: Int = 3,
        dispatchPersistence: FakeNotificationDispatchPersistencePort = FakeNotificationDispatchPersistencePort(persistence),
        resolver: FakeRecipientResolverPort = FakeRecipientResolverPort(),
        clock: Clock = this.clock,
    ): DispatchNotificationService {
        return DispatchNotificationService(
            notificationPersistencePort = persistence,
            dispatchPersistencePort = dispatchPersistence,
            deduplicationPort = deduplication,
            recipientResolverPort = resolver,
            idempotencyKeyPort = idempotency,
            senderRouter = NotificationSenderRouter(listOf(sender)),
            policy = DispatchNotificationPolicy(
                workerId = "worker-1",
                dedupeTtl = DEDUPE_TTL,
                idempotencyKeyTtl = IDEMPOTENCY_KEY_TTL,
                retryPolicy = RetryPolicy(
                    maxAttempts = maxAttempts,
                    baseDelay = Duration.ofSeconds(10),
                    maxDelay = Duration.ofMinutes(1),
                ),
                processingVisibilityTimeout = Duration.ofSeconds(30),
                recoveryBatchSize = 10,
            ),
            clock = clock,
        )
    }

    private fun requestedNotification(origin: NotificationOrigin = NotificationOrigin.NONE): Notification {
        return Notification.request(
            requestId = REQUEST_ID,
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = RECIPIENT_ID,
            message = MESSAGE,
            origin = origin,
            now = now.minusSeconds(10),
        )
    }

    private fun processingNotification(): Notification {
        return requestedNotification().markProcessing(now.minusSeconds(4), "worker-1")
    }

    private fun retryWaitNotification(): Notification {
        return requestedNotification()
            .markProcessing(now.minusSeconds(4), "worker-1")
            .markFailed(now.minusSeconds(3), "rate-limited")
            .markRetryWait(now.minusSeconds(2), "rate-limited")
    }

    private fun notificationIn(status: NotificationStatus): Notification {
        val processing = requestedNotification().markProcessing(now.minusSeconds(4), "other-worker")
        return when (status) {
            NotificationStatus.PROCESSING -> processing
            NotificationStatus.SENT -> processing.markSent(now.minusSeconds(3))
            NotificationStatus.SUPPRESSED -> processing.markSuppressed(now.minusSeconds(3), "binding revoked")
            NotificationStatus.DEAD -> processing
                .markFailed(now.minusSeconds(3), "invalid recipient")
                .markDead(now.minusSeconds(3), "invalid recipient")
            NotificationStatus.OUTCOME_UNKNOWN -> {
                processing.markOutcomeUnknown(now.minusSeconds(3), "vendor outcome unknown")
            }
            else -> error("unsupported status: $status")
        }
    }

    private fun timeoutFailure(): RetryFailure {
        return RetryFailure.of(RetryFailureCode.VENDOR_TIMEOUT)
    }

    private fun rateLimitedFailure(): RetryFailure {
        return RetryFailure.of(RetryFailureCode.VENDOR_RATE_LIMITED)
    }

    private fun invalidRecipientFailure(): RetryFailure {
        return RetryFailure.of(RetryFailureCode.INVALID_RECIPIENT)
    }

    private fun outcomeUnknownFailure(): RetryFailure {
        return RetryFailure.of(RetryFailureCode.VENDOR_OUTCOME_UNKNOWN)
    }

    private companion object {
        const val SENT_GUARD_KEY = "notification:sent:$REQUEST_ID"
    }

    private fun resolveException(code: RetryFailureCode): RecipientResolveException {
        return RecipientResolveException(
            recipientId = RECIPIENT_ID,
            channel = NotificationChannel.SLACK,
            failure = RetryFailure.of(code),
        )
    }

    private fun command(notificationId: NotificationId): DispatchNotificationCommand {
        return DispatchNotificationCommand(
            notificationId = notificationId,
            requestId = REQUEST_ID,
            channel = NotificationChannel.SLACK,
            recipientId = RECIPIENT_ID,
            message = MESSAGE,
        )
    }
}
