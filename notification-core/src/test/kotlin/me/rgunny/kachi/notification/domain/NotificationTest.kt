package me.rgunny.kachi.notification.domain

import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUEST_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.domain.NotificationOrigin
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ORIGIN
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@DisplayName("Notification")
class NotificationTest {
    private val now = NOW

    @Test
    @DisplayName("요청 필수값을 검증하고 REQUESTED 상태로 생성한다")
    fun request() {
        val notification = notification()

        assertEquals(NotificationStatus.REQUESTED, notification.status)
        assertEquals(now, notification.requestedAt)
        assertEquals(now, notification.updatedAt)
        assertEquals(0, notification.dispatchAttempts)
        assertNull(notification.failureReason)
        assertTrue(notification.uncommittedHistories.isEmpty())

        assertFailsWith<IllegalArgumentException> {
            Notification.request("", "api", NotificationChannel.SLACK, "user", "message", NotificationOrigin.NONE, now)
        }
        assertFailsWith<IllegalArgumentException> {
            Notification.request(REQUEST_ID, " ", NotificationChannel.SLACK, "user", "message", NotificationOrigin.NONE, now)
        }
        assertFailsWith<IllegalArgumentException> {
            Notification.request(REQUEST_ID, REQUESTER, NotificationChannel.SLACK, "", "message", NotificationOrigin.NONE, now)
        }
        assertFailsWith<IllegalArgumentException> {
            Notification.request(REQUEST_ID, REQUESTER, NotificationChannel.SLACK, "user", " ", NotificationOrigin.NONE, now)
        }
    }

    @Test
    @DisplayName("REQUESTED에서 claim하면 PROCESSING으로 전이하고 claim 정보와 이력을 남긴다")
    fun processingFromRequested() {
        val notification = notification()
        val claimedAt = now.plusSeconds(1)

        val processing = notification.markProcessing(claimedAt, "worker-1")

        assertEquals(NotificationStatus.PROCESSING, processing.status)
        assertEquals(claimedAt, processing.claimedAt)
        assertEquals("worker-1", processing.claimedBy)
        assertEquals(1, processing.uncommittedHistories.size)
        val history = processing.uncommittedHistories.single()
        assertEquals(NotificationStatus.REQUESTED, history.fromStatus)
        assertEquals(NotificationStatus.PROCESSING, history.toStatus)
        assertEquals(NotificationStatus.REQUESTED, notification.status)
        assertTrue(notification.uncommittedHistories.isEmpty())
    }

    @Test
    @DisplayName("RETRY_WAIT에서 claim하면 RETRY_WAIT에서 PROCESSING으로 가는 이력을 남긴다")
    fun processingFromRetryWait() {
        val retryWait = notification()
            .markProcessing(now.plusSeconds(1), "worker-1")
            .markFailed(now.plusSeconds(2), "rate-limited")
            .markRetryWait(now.plusSeconds(2), "rate-limited")

        val processing = retryWait.markProcessing(now.plusSeconds(3), "worker-2")

        assertEquals(NotificationStatus.PROCESSING, processing.status)
        assertEquals("worker-2", processing.claimedBy)
        assertEquals(NotificationStatus.RETRY_WAIT, processing.uncommittedHistories.last().fromStatus)
        assertEquals(NotificationStatus.PROCESSING, processing.uncommittedHistories.last().toStatus)
        assertEquals(NotificationStatus.RETRY_WAIT, retryWait.status)
    }

    @Test
    @DisplayName("운영자 복구로 REQUESTED가 된 알림은 다시 claim할 수 있다")
    fun processingAfterRecoverDeadToRequested() {
        val recovered = notification()
            .markProcessing(now.plusSeconds(1), "worker-1")
            .markFailed(now.plusSeconds(2), "invalid-recipient")
            .markDead(now.plusSeconds(2), "invalid-recipient")
            .recoverDeadToRequested(now.plusSeconds(3), "operator retry")

        val processing = recovered.markProcessing(now.plusSeconds(4), "worker-2")

        assertEquals(NotificationStatus.PROCESSING, processing.status)
        assertEquals(
            listOf(
                NotificationStatus.DEAD to NotificationStatus.REQUESTED,
                NotificationStatus.REQUESTED to NotificationStatus.PROCESSING,
            ),
            processing.uncommittedHistories.takeLast(2).map { it.fromStatus to it.toStatus },
        )
        assertEquals(NotificationStatus.REQUESTED, recovered.status)
    }

    @Test
    @DisplayName("발송 성공은 PROCESSING에서 SENT로 전이하고 시도 횟수를 증가시킨다")
    fun sentTransition() {
        val notification = notification()
        val processedAt = now.plusSeconds(1)
        val sentAt = now.plusSeconds(2)

        val processing = notification.markProcessing(processedAt, "worker-1")
        assertEquals(processedAt, processing.claimedAt)
        assertEquals("worker-1", processing.claimedBy)
        assertNull(notification.claimedAt)
        assertNull(notification.claimedBy)

        val sent = processing.markSent(sentAt)

        assertEquals(NotificationStatus.SENT, sent.status)
        assertEquals(1, sent.dispatchAttempts)
        assertNull(sent.claimedAt)
        assertNull(sent.claimedBy)
        assertEquals(sentAt, sent.updatedAt)
        assertEquals(
            listOf(NotificationStatus.REQUESTED, NotificationStatus.PROCESSING),
            sent.uncommittedHistories.map { it.fromStatus },
        )
        assertEquals(
            listOf(NotificationStatus.PROCESSING, NotificationStatus.SENT),
            sent.uncommittedHistories.map { it.toStatus },
        )
        assertEquals(NotificationStatus.PROCESSING, processing.status)
        assertEquals(0, processing.dispatchAttempts)
        assertEquals(processedAt, processing.claimedAt)
        assertEquals(1, processing.uncommittedHistories.size)
    }

    @Test
    @DisplayName("재시도 가능한 실패는 FAILED를 거쳐 RETRY_WAIT로 전이한다")
    fun retryWaitTransition() {
        val processing = notification().markProcessing(now.plusSeconds(1), "worker-1")

        val failed = processing.markFailed(now.plusSeconds(2), "rate-limited")

        assertEquals(NotificationStatus.FAILED, failed.status)
        assertEquals(1, failed.dispatchAttempts)
        assertEquals("rate-limited", failed.failureReason)
        assertNull(failed.claimedAt)
        assertNull(failed.claimedBy)
        assertTrue(failed.canRetry(maxAttempts = 2))
        assertEquals(NotificationStatus.PROCESSING, processing.status)
        assertNull(processing.failureReason)

        val retryWait = failed.markRetryWait(now.plusSeconds(3), "rate-limited")

        assertEquals(NotificationStatus.RETRY_WAIT, retryWait.status)
        assertEquals(1, retryWait.dispatchAttempts)
        assertEquals("rate-limited", retryWait.failureReason)
        assertEquals(NotificationStatus.FAILED, failed.status)
    }

    @Test
    @DisplayName("재시도 한도에 도달한 실패는 DEAD로 전이하고 DEAD 멱등 호출은 무시한다")
    fun deadTransition() {
        val failed = notification()
            .markProcessing(now.plusSeconds(1), "worker-1")
            .markFailed(now.plusSeconds(2), "invalid-recipient")

        assertFalse(failed.canRetry(maxAttempts = 1))

        val dead = failed
            .markDead(now.plusSeconds(3), "invalid-recipient")
            .markDead(now.plusSeconds(4), "ignored")

        assertEquals(NotificationStatus.DEAD, dead.status)
        assertEquals("invalid-recipient", dead.failureReason)
        assertEquals(3, dead.uncommittedHistories.size)
        assertEquals(NotificationStatus.FAILED, failed.status)
        assertEquals(2, failed.uncommittedHistories.size)
    }

    @Test
    @DisplayName("운영자 복구는 DEAD를 REQUESTED로 되돌리고 실패 snapshot을 초기화한다")
    fun recoverDeadToRequested() {
        val dead = notification()
            .markProcessing(now.plusSeconds(2), "worker-1")
            .markFailed(now.plusSeconds(3), "invalid-recipient")
            .markDead(now.plusSeconds(4), "invalid-recipient")

        val recovered = dead.recoverDeadToRequested(now.plusSeconds(5), "operator retry")

        assertEquals(NotificationStatus.REQUESTED, recovered.status)
        assertNull(recovered.failureReason)
        assertEquals(0, recovered.dispatchAttempts)
        assertNull(recovered.claimedAt)
        assertNull(recovered.claimedBy)
        assertEquals(NotificationStatus.DEAD, recovered.uncommittedHistories.last().fromStatus)
        assertEquals(NotificationStatus.REQUESTED, recovered.uncommittedHistories.last().toStatus)
        assertEquals("operator retry", recovered.uncommittedHistories.last().reason)
        assertEquals(NotificationStatus.DEAD, dead.status)
        assertEquals("invalid-recipient", dead.failureReason)
        assertEquals(1, dead.dispatchAttempts)
        assertEquals(3, dead.uncommittedHistories.size)
    }

    @ParameterizedTest
    @EnumSource(value = NotificationStatus::class, mode = EnumSource.Mode.EXCLUDE, names = ["DEAD"])
    @DisplayName("DEAD가 아니면 운영자 복구를 거부한다")
    fun rejectRecoverFromOtherStatus(status: NotificationStatus) {
        assertFailsWith<IllegalStateException> { restored(status).recoverDeadToRequested(now.plusSeconds(1), "operator retry") }
    }

    @Test
    @DisplayName("허용되지 않은 상태 전이는 예외로 차단한다")
    fun rejectInvalidTransitions() {
        val notification = notification()
        val processing = notification.markProcessing(now.plusSeconds(1), "worker-1")
        val failed = processing.markFailed(now.plusSeconds(2), "failed")
        val notClaimable = listOf(
            processing.markSent(now.plusSeconds(2)),
            failed,
            processing.markSuppressed(now.plusSeconds(2), "binding revoked"),
            failed.markDead(now.plusSeconds(2), "failed"),
            processing.markOutcomeUnknown(now.plusSeconds(2), "response timeout"),
        )

        assertEquals(
            listOf(
                NotificationStatus.SENT,
                NotificationStatus.FAILED,
                NotificationStatus.SUPPRESSED,
                NotificationStatus.DEAD,
                NotificationStatus.OUTCOME_UNKNOWN,
            ),
            notClaimable.map { it.status },
        )
        notClaimable.forEach {
            assertFailsWith<IllegalStateException> { it.markProcessing(now.plusSeconds(3), "worker-2") }
        }
        assertFailsWith<IllegalStateException> {
            notification.markSent(now.plusSeconds(1))
        }
        assertFailsWith<IllegalStateException> {
            notification.markFailed(now.plusSeconds(1), "failed")
        }
        assertFailsWith<IllegalArgumentException> {
            notification.canRetry(0)
        }
    }

    @Test
    @DisplayName("요청 출처를 보존한다")
    fun keepsOrigin() {
        val notification = Notification.request(
            requestId = REQUEST_ID,
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = MESSAGE,
            origin = ORIGIN,
            now = now,
        )

        assertEquals(ORIGIN, notification.origin)
        assertEquals(ORIGIN, notification.markProcessing(now.plusSeconds(1), "worker-1").origin)
    }

    @Test
    @DisplayName("수신처가 유효하지 않으면 PROCESSING에서 SUPPRESSED로 전이하고 이력을 남긴다")
    fun suppressedTransition() {
        val suppressedAt = now.plusSeconds(3)
        val processing = notification().markProcessing(now.plusSeconds(2), "worker-1")

        val suppressed = processing.markSuppressed(suppressedAt, "binding revoked")

        assertEquals(NotificationStatus.SUPPRESSED, suppressed.status)
        assertEquals("binding revoked", suppressed.failureReason)
        assertEquals(suppressedAt, suppressed.lastTransitionAt)
        assertNull(suppressed.claimedAt)
        assertNull(suppressed.claimedBy)
        assertEquals(0, suppressed.dispatchAttempts)
        val history = suppressed.uncommittedHistories.last()
        assertEquals(NotificationStatus.PROCESSING, history.fromStatus)
        assertEquals(NotificationStatus.SUPPRESSED, history.toStatus)
        assertFailsWith<IllegalArgumentException> { processing.markSuppressed(suppressedAt, " ") }
    }

    @ParameterizedTest
    @EnumSource(value = NotificationStatus::class, mode = EnumSource.Mode.EXCLUDE, names = ["PROCESSING"])
    @DisplayName("PROCESSING이 아니면 SUPPRESSED로 전이할 수 없다")
    fun rejectSuppressedFromOtherStatus(status: NotificationStatus) {
        val notification = restored(status)

        assertFailsWith<IllegalStateException> { notification.markSuppressed(now.plusSeconds(1), "binding revoked") }
    }

    @Test
    @DisplayName("나갔는지 모르는 발송은 PROCESSING에서 OUTCOME_UNKNOWN으로 끝나고 시도 횟수를 증가시킨다")
    fun outcomeUnknownTransition() {
        val endedAt = now.plusSeconds(3)
        val processing = notification().markProcessing(now.plusSeconds(2), "worker-1")

        val unknown = processing.markOutcomeUnknown(endedAt, "response timeout")

        assertEquals(NotificationStatus.OUTCOME_UNKNOWN, unknown.status)
        assertEquals("response timeout", unknown.failureReason)
        assertEquals(endedAt, unknown.lastTransitionAt)
        assertNull(unknown.claimedAt)
        assertNull(unknown.claimedBy)
        assertEquals(1, unknown.dispatchAttempts)
        val history = unknown.uncommittedHistories.last()
        assertEquals(NotificationStatus.PROCESSING, history.fromStatus)
        assertEquals(NotificationStatus.OUTCOME_UNKNOWN, history.toStatus)
        assertEquals("response timeout", history.reason)
        assertEquals(NotificationStatus.PROCESSING, processing.status)
        assertEquals("worker-1", processing.claimedBy)
        assertEquals(0, processing.dispatchAttempts)
        assertFailsWith<IllegalArgumentException> { processing.markOutcomeUnknown(endedAt, " ") }
    }

    @ParameterizedTest
    @EnumSource(value = NotificationStatus::class, mode = EnumSource.Mode.EXCLUDE, names = ["PROCESSING"])
    @DisplayName("PROCESSING이 아니면 OUTCOME_UNKNOWN으로 전이할 수 없다")
    fun rejectOutcomeUnknownFromOtherStatus(status: NotificationStatus) {
        assertFailsWith<IllegalStateException> { restored(status).markOutcomeUnknown(now.plusSeconds(1), "response timeout") }
    }

    @ParameterizedTest
    @EnumSource(value = NotificationStatus::class, names = ["REQUESTED", "RETRY_WAIT"])
    @DisplayName("멈춘 알림은 시도 횟수를 유지한 채 REQUESTED로 되돌린다")
    fun republishStalled(status: NotificationStatus) {
        val stalled = restored(status, failureReason = "broker-down", dispatchAttempts = 2)
        val republishedAt = now.plusSeconds(600)

        val republished = stalled.republishToRequested(republishedAt, "stalled")

        assertEquals(NotificationStatus.REQUESTED, republished.status)
        assertEquals(2, republished.dispatchAttempts)
        assertNull(republished.failureReason)
        assertEquals(republishedAt, republished.lastTransitionAt)
        val history = republished.uncommittedHistories.single()
        assertEquals(status, history.fromStatus)
        assertEquals(NotificationStatus.REQUESTED, history.toStatus)
        assertEquals("stalled", history.reason)
        assertEquals(status, stalled.status)
    }

    @ParameterizedTest
    @EnumSource(value = NotificationStatus::class, names = ["REQUESTED", "RETRY_WAIT"])
    @DisplayName("재발행 기한을 넘긴 알림은 시도 횟수를 유지한 채 DEAD로 끝난다")
    fun expireStalled(status: NotificationStatus) {
        val stalled = restored(status, dispatchAttempts = 1)
        val expiredAt = now.plusSeconds(600)

        val expired = stalled.expireToDead(expiredAt, "republish deadline exceeded")

        assertEquals(NotificationStatus.DEAD, expired.status)
        assertEquals(1, expired.dispatchAttempts)
        assertEquals("republish deadline exceeded", expired.failureReason)
        assertEquals(expiredAt, expired.lastTransitionAt)
        val history = expired.uncommittedHistories.single()
        assertEquals(status, history.fromStatus)
        assertEquals(NotificationStatus.DEAD, history.toStatus)
        assertEquals("republish deadline exceeded", history.reason)
        assertEquals(status, stalled.status)
    }

    @ParameterizedTest
    @EnumSource(
        value = NotificationStatus::class,
        mode = EnumSource.Mode.EXCLUDE,
        names = ["REQUESTED", "RETRY_WAIT"],
    )
    @DisplayName("멈춘 상태가 아니면 재발행하거나 기한으로 끝낼 수 없다")
    fun rejectRepublishAndExpireFromOtherStatus(status: NotificationStatus) {
        val notification = restored(status)

        assertFailsWith<IllegalStateException> { notification.republishToRequested(now.plusSeconds(1), "stalled") }
        assertFailsWith<IllegalStateException> { notification.expireToDead(now.plusSeconds(1), "deadline") }
    }

    @Test
    @DisplayName("재발행과 기한 종료는 빈 사유를 받지 않는다")
    fun rejectBlankReasonOfRepublishAndExpire() {
        val stalled = restored(NotificationStatus.REQUESTED)

        assertFailsWith<IllegalArgumentException> { stalled.republishToRequested(now.plusSeconds(1), " ") }
        assertFailsWith<IllegalArgumentException> { stalled.expireToDead(now.plusSeconds(1), " ") }
    }

    @ParameterizedTest
    @EnumSource(NotificationStatus::class)
    @DisplayName("재발송은 상태와 관계없이 같은 내용의 새 알림을 만들고 원래 알림은 횟수만 올린다")
    fun resend(status: NotificationStatus) {
        val original = restored(status, failureReason = "timeout", dispatchAttempts = 2, origin = ORIGIN)
        val resentAt = now.plusSeconds(10)

        val resent = original.resend(resentAt, "customer request")

        val created = resent.created
        assertNotEquals(original.id, created.id)
        assertEquals("resend:${original.id.id}:1", created.requestId)
        assertEquals(NotificationResend(original.id, "customer request"), created.resend)
        assertEquals(NotificationStatus.REQUESTED, created.status)
        assertEquals(original.requester, created.requester)
        assertEquals(original.channel, created.channel)
        assertEquals(original.recipientId, created.recipientId)
        assertEquals(original.message, created.message)
        assertEquals(ORIGIN.copy(earliestCollectedAt = null), created.origin)
        assertEquals(resentAt, created.requestedAt)
        assertEquals(0, created.dispatchAttempts)
        assertEquals(0, created.resendCount)
        assertNull(created.failureReason)

        val counted = resent.original
        assertEquals(original.id, counted.id)
        assertEquals(1, counted.resendCount)
        assertEquals(resentAt, counted.updatedAt)
        assertEquals(status, counted.status)
        assertEquals(original.lastTransitionAt, counted.lastTransitionAt)
        assertEquals("timeout", counted.failureReason)
        assertEquals(2, counted.dispatchAttempts)
        assertEquals(original.claimedAt, counted.claimedAt)
        assertEquals(original.claimedBy, counted.claimedBy)
        assertTrue(counted.uncommittedHistories.isEmpty())
        assertEquals(0, original.resendCount)
        assertEquals(now, original.updatedAt)
    }

    @Test
    @DisplayName("재발송을 되풀이하면 순번만 오르고, 재발송된 알림을 다시 보내도 requestId가 길어지지 않는다")
    fun resendRepeatedly() {
        val original = restored(NotificationStatus.SENT)

        val second = original.resend(now.plusSeconds(1), "first").original.resend(now.plusSeconds(2), "second")
        val third = second.created.resend(now.plusSeconds(3), "third")

        assertEquals("resend:${original.id.id}:2", second.created.requestId)
        assertEquals(2, second.original.resendCount)
        assertEquals("resend:${second.created.id.id}:1", third.created.requestId)
        assertEquals(second.created.resend, third.original.resend)
    }

    @Test
    @DisplayName("재발송은 빈 사유를 받지 않는다")
    fun rejectBlankReasonOfResend() {
        assertFailsWith<IllegalArgumentException> { restored(NotificationStatus.SENT).resend(now, " ") }
    }

    private fun restored(
        status: NotificationStatus,
        failureReason: String? = null,
        dispatchAttempts: Int = 0,
        origin: NotificationOrigin = NotificationOrigin.NONE,
    ): Notification {
        val processing = status == NotificationStatus.PROCESSING
        return Notification.restore(
            id = NotificationId.newId(),
            requestId = REQUEST_ID,
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = MESSAGE,
            origin = origin,
            requestedAt = now,
            status = status,
            failureReason = failureReason,
            updatedAt = now,
            lastTransitionAt = now,
            dispatchAttempts = dispatchAttempts,
            resendCount = 0,
            resend = null,
            claimedAt = now.takeIf { processing },
            claimedBy = "worker-1".takeIf { processing },
        )
    }

    private fun notification(requestId: String = REQUEST_ID): Notification {
        return Notification.request(
            requestId = requestId,
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = MESSAGE,
            origin = NotificationOrigin.NONE,
            now = now,
        )
    }
}
