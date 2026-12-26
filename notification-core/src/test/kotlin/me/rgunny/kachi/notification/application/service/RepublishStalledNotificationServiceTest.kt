package me.rgunny.kachi.notification.application.service

import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.RepublishStalledNotificationResult
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRepublishPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotification
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.domain.retry.ExponentialBackoffPolicy
import me.rgunny.kachi.notification.domain.retry.RetryPolicy
import me.rgunny.kachi.notification.fake.FakeEventSerializer
import me.rgunny.kachi.notification.fake.FakeNotificationRepublishPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.CLOCK
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DISPATCH_TOPIC
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ORIGIN
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUEST_ID
import me.rgunny.kachi.notification.support.AdvancingClock
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@DisplayName("RepublishStalledNotificationService")
class RepublishStalledNotificationServiceTest {

    private val serializer = FakeEventSerializer()

    @ParameterizedTest
    @EnumSource(NotificationStatus::class, names = ["REQUESTED", "RETRY_WAIT"])
    @DisplayName("멈춘 알림을 REQUESTED로 되돌리고 새 outbox와 함께 저장한다")
    fun republishWithNewOutbox(status: NotificationStatus) = runSuspend {
        val stalled = stalled(status = status, stalledFor = Duration.ofMinutes(11), dispatchAttempts = 1)
        val persistence = FakeNotificationRepublishPersistencePort(listOf(stalled))

        val result = service(persistence).republishStalled()

        assertEquals(result(republished = 1), result)
        val requested = persistence.requested.single()
        assertEquals(NotificationStatus.REQUESTED, requested.status)
        assertEquals(1, requested.dispatchAttempts)
        val outbox = persistence.outboxes.single()
        assertEquals(stalled.notification.id, outbox.notificationId)
        assertEquals(NotificationOutboxStatus.PENDING, outbox.outboxStatus)
        assertEquals(DISPATCH_TOPIC, outbox.topic)
        assertEquals(RECIPIENT_ID, outbox.partitionKey)
        assertEquals(stalled.notification.id, serializer.messages.single().notificationId)
        assertEquals(MESSAGE, serializer.messages.single().message)
    }

    @Test
    @DisplayName("DEAD outbox가 있으면 그 outbox를 되살린다")
    fun reviveDeadOutbox() = runSuspend {
        val dead = deadOutbox()
        val stalled = stalled(unpublishedOutbox = dead)
        val persistence = FakeNotificationRepublishPersistencePort(listOf(stalled))

        val result = service(persistence).republishStalled()

        assertEquals(result(republished = 1), result)
        val outbox = persistence.outboxes.single()
        assertEquals(dead.id, outbox.id)
        assertEquals(NotificationOutboxStatus.PENDING, outbox.outboxStatus)
        assertEquals(emptyList(), serializer.messages)
    }

    @Test
    @DisplayName("PENDING이나 PUBLISHING outbox가 있는 알림은 기한을 넘겨도 바꾸지 않는다")
    fun leaveNotificationWithLiveOutbox() = runSuspend {
        val pending = newOutbox()
        val persistence = FakeNotificationRepublishPersistencePort(
            listOf(
                stalled(unpublishedOutbox = pending),
                stalled(
                    requestedAt = NOW.minus(EXPIRES_AFTER),
                    unpublishedOutbox = pending.markPublishing(NOW, "publisher-1"),
                ),
            ),
        )

        val result = service(persistence).republishStalled()

        assertEquals(result(waiting = 2), result)
        assertEquals(emptyList(), persistence.requested)
        assertEquals(emptyList(), persistence.expired)
    }

    @Test
    @DisplayName("재발행한 횟수만큼 늘어난 간격이 지나야 다시 발행한다")
    fun waitLongerAfterEachRepublish() = runSuspend {
        val waiting = stalled(republishCount = 1, stalledFor = Duration.ofMinutes(19))
        val due = stalled(republishCount = 1, stalledFor = Duration.ofMinutes(20))
        val persistence = FakeNotificationRepublishPersistencePort(listOf(waiting, due))

        val result = service(persistence).republishStalled()

        assertEquals(result(republished = 1, waiting = 1), result)
        assertEquals(due.notification.id, persistence.requested.single().id)
    }

    @Test
    @DisplayName("재발행 간격은 상태에 들어온 때와 마지막 발행 가운데 늦은 때부터 센다")
    fun waitAfterLastPublish() = runSuspend {
        val justPublished = stalled(
            stalledFor = Duration.ofHours(1),
            lastPublishedAt = NOW.minus(Duration.ofMinutes(9)),
        )
        val due = stalled(
            stalledFor = Duration.ofHours(1),
            lastPublishedAt = NOW.minus(BASE_DELAY),
        )
        val persistence = FakeNotificationRepublishPersistencePort(listOf(justPublished, due))

        val result = service(persistence).republishStalled()

        assertEquals(result(republished = 1, waiting = 1), result)
        assertEquals(due.notification.id, persistence.requested.single().id)
    }

    @Test
    @DisplayName("기한을 넘겼어도 방금 발행한 알림은 끝내지 않는다")
    fun leaveJustPublishedNotificationPastDeadline() = runSuspend {
        val stalled = stalled(
            requestedAt = NOW.minus(EXPIRES_AFTER),
            stalledFor = Duration.ofHours(1),
            lastPublishedAt = NOW.minus(Duration.ofMinutes(9)),
        )
        val persistence = FakeNotificationRepublishPersistencePort(listOf(stalled))

        val result = service(persistence).republishStalled()

        assertEquals(result(waiting = 1), result)
        assertEquals(emptyList(), persistence.expired)
    }

    @Test
    @DisplayName("기한에 닿은 알림은 재발행 간격을 기다리지 않고 사유와 함께 DEAD로 끝낸다")
    fun expireAtDeadline() = runSuspend {
        val stalled = stalled(
            requestedAt = NOW.minus(EXPIRES_AFTER),
            republishCount = 5,
            stalledFor = Duration.ofMinutes(11),
        )
        val persistence = FakeNotificationRepublishPersistencePort(listOf(stalled))

        val result = service(persistence).republishStalled()

        assertEquals(result(expired = 1), result)
        assertEquals(NotificationStatus.DEAD, persistence.expired.single().status)
        assertEquals("republish-expired", persistence.expired.single().failureReason)
        assertEquals(emptyList(), persistence.outboxes)
    }

    @Test
    @DisplayName("기한 직전의 알림은 끝내지 않고 다시 발행한다")
    fun republishJustBeforeDeadline() = runSuspend {
        val stalled = stalled(requestedAt = NOW.minus(EXPIRES_AFTER).plusMillis(1))
        val persistence = FakeNotificationRepublishPersistencePort(listOf(stalled))

        val result = service(persistence).republishStalled()

        assertEquals(result(republished = 1), result)
    }

    @Test
    @DisplayName("기한을 넘겼어도 현재 상태에 머문 시간이 첫 간격보다 짧은 알림은 조회 대상이 아니다")
    fun leaveRecentlyEnteredNotification() = runSuspend {
        val recovered = stalled(
            requestedAt = NOW.minus(EXPIRES_AFTER.multipliedBy(2)),
            stalledFor = Duration.ofMinutes(9),
        )
        val persistence = FakeNotificationRepublishPersistencePort(listOf(recovered))

        val result = service(persistence).republishStalled()

        assertEquals(result(), result)
    }

    @Test
    @DisplayName("조회한 뒤 바뀐 알림은 conflicted로 센다")
    fun countConflicted() = runSuspend {
        val republishing = stalled()
        val expiring = stalled(requestedAt = NOW.minus(EXPIRES_AFTER))
        val persistence = FakeNotificationRepublishPersistencePort(listOf(republishing, expiring)).also {
            it.conflicting += listOf(republishing.notification.id, expiring.notification.id)
        }

        val result = service(persistence).republishStalled()

        assertEquals(result(conflicted = 2), result)
    }

    @Test
    @DisplayName("알림 하나의 저장이 실패해도 나머지를 처리한다")
    fun continueAfterFailure() = runSuspend {
        val failing = stalled(stalledFor = Duration.ofMinutes(30))
        val next = stalled(stalledFor = Duration.ofMinutes(20))
        val persistence = FakeNotificationRepublishPersistencePort(listOf(failing, next)).also {
            it.failing[failing.notification.id] = IllegalStateException("save failed")
        }

        val result = service(persistence).republishStalled()

        assertEquals(result(republished = 1, failed = 1), result)
        assertEquals(next.notification.id, persistence.requested.single().id)
    }

    @Test
    @DisplayName("취소는 실패로 세지 않고 그대로 던진다")
    fun propagateCancellation() {
        val stalled = stalled()
        val persistence = FakeNotificationRepublishPersistencePort(listOf(stalled)).also {
            it.failing[stalled.notification.id] = CancellationException("shutdown")
        }

        assertFailsWith<CancellationException> {
            runSuspend { service(persistence).republishStalled() }
        }
    }

    @Test
    @DisplayName("아직 때가 되지 않은 알림이 한 쪽을 다 채워도 뒤의 알림을 처리한다")
    fun reachNotificationBehindWaitingOnes() = runSuspend {
        val waiting = (1..3).map { stalled(republishCount = 3, stalledFor = Duration.ofMinutes(60)) }
        val due = stalled(stalledFor = Duration.ofMinutes(11))
        val persistence = FakeNotificationRepublishPersistencePort(waiting + due)

        val result = service(persistence, batchSize = 2, scanLimit = 10).republishStalled()

        assertEquals(result(republished = 1, waiting = 3), result)
        assertEquals(due.notification.id, persistence.requested.single().id)
    }

    @Test
    @DisplayName("한 주기에 바꾸는 알림은 batchSize까지다")
    fun stopAtBatchSize() = runSuspend {
        val persistence = FakeNotificationRepublishPersistencePort((1..5).map { stalled() })

        val result = service(persistence, batchSize = 2, scanLimit = 10).republishStalled()

        assertEquals(result(republished = 2), result)
        assertEquals(listOf(2), persistence.limits)
    }

    @Test
    @DisplayName("한 주기에 조회하는 알림은 scanLimit까지이고 닿았음을 결과에 남긴다")
    fun stopAtScanLimit() = runSuspend {
        val waiting = (1..5).map { stalled(republishCount = 3) }
        val persistence = FakeNotificationRepublishPersistencePort(waiting)

        val result = service(persistence, batchSize = 2, scanLimit = 3).republishStalled()

        assertEquals(result(waiting = 3, scanLimitReached = true), result)
        assertEquals(listOf(2, 1), persistence.limits)
    }

    @Test
    @DisplayName("주기가 도는 사이 기한을 넘긴 알림은 재발행하지 않고 끝낸다")
    fun expireDuringLongTick() = runSuspend {
        val stalled = stalled(requestedAt = NOW.minus(EXPIRES_AFTER).plusSeconds(60))
        val persistence = FakeNotificationRepublishPersistencePort(listOf(stalled))

        val result = service(persistence, clock = AdvancingClock(step = Duration.ofMinutes(5))).republishStalled()

        assertEquals(result(expired = 1), result)
        assertEquals(NOW.plus(Duration.ofMinutes(5)), persistence.expired.single().lastTransitionAt)
    }

    @Test
    @DisplayName("첫 재발행 간격보다 길지 않은 기한은 받지 않는다")
    fun rejectDeadlineWithinFirstDelay() {
        assertFailsWith<IllegalArgumentException> {
            policy(expiresAfter = BASE_DELAY)
        }
    }

    private fun service(
        persistence: NotificationRepublishPersistencePort,
        batchSize: Int = 10,
        scanLimit: Int = 100,
        clock: Clock = CLOCK,
    ): RepublishStalledNotificationService {
        return RepublishStalledNotificationService(
            republishPersistencePort = persistence,
            eventSerializer = serializer,
            policy = policy(batchSize = batchSize, scanLimit = scanLimit),
            clock = clock,
        )
    }

    private fun policy(
        expiresAfter: Duration = EXPIRES_AFTER,
        batchSize: Int = 10,
        scanLimit: Int = 100,
    ): RepublishStalledNotificationPolicy {
        return RepublishStalledNotificationPolicy(
            dispatchTopic = DISPATCH_TOPIC,
            backoff = ExponentialBackoffPolicy(baseDelay = BASE_DELAY, maxDelay = Duration.ofHours(2)),
            expiresAfter = expiresAfter,
            batchSize = batchSize,
            scanLimit = scanLimit,
        )
    }

    private fun result(
        republished: Int = 0,
        expired: Int = 0,
        waiting: Int = 0,
        conflicted: Int = 0,
        failed: Int = 0,
        scanLimitReached: Boolean = false,
    ): RepublishStalledNotificationResult {
        return RepublishStalledNotificationResult(
            republished = republished,
            expired = expired,
            waiting = waiting,
            conflicted = conflicted,
            failed = failed,
            scanLimitReached = scanLimitReached,
            tickedAt = NOW,
        )
    }

    private fun stalled(
        status: NotificationStatus = NotificationStatus.REQUESTED,
        requestedAt: Instant = NOW.minus(Duration.ofHours(3)),
        stalledFor: Duration = Duration.ofMinutes(11),
        dispatchAttempts: Int = 0,
        republishCount: Int = 0,
        unpublishedOutbox: NotificationOutbox? = null,
        lastPublishedAt: Instant? = null,
    ): StalledNotification {
        val enteredAt = NOW.minus(stalledFor)
        return StalledNotification(
            notification = Notification.restore(
                id = NotificationId.newId(),
                requestId = REQUEST_ID,
                requester = REQUESTER,
                channel = NotificationChannel.SLACK,
                recipientId = RECIPIENT_ID,
                message = MESSAGE,
                origin = ORIGIN,
                requestedAt = requestedAt,
                status = status,
                failureReason = null,
                updatedAt = enteredAt,
                lastTransitionAt = enteredAt,
                dispatchAttempts = dispatchAttempts,
                resendCount = 0,
                resend = null,
                claimedAt = null,
                claimedBy = null,
            ),
            republishCount = republishCount,
            unpublishedOutbox = unpublishedOutbox,
            lastPublishedAt = lastPublishedAt,
        )
    }

    private fun newOutbox(): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = NotificationId.newId(),
            topic = DISPATCH_TOPIC,
            partitionKey = RECIPIENT_ID,
            eventPayload = "payload",
            now = NOW.minus(Duration.ofHours(1)),
        )
    }

    private fun deadOutbox(): NotificationOutbox {
        val dead = newOutbox()
            .markPublishing(NOW.minus(Duration.ofMinutes(50)), "publisher-1")
            .recordFailure(
                reason = "broker down",
                retryPolicy = RetryPolicy(
                    maxAttempts = 1,
                    baseDelay = Duration.ofSeconds(1),
                    maxDelay = Duration.ofSeconds(1),
                ),
                now = NOW.minus(Duration.ofMinutes(50)),
            )
        assertEquals(NotificationOutboxStatus.DEAD, dead.outboxStatus)
        assertNull(dead.claimedAt)
        return dead
    }

    private companion object {
        val BASE_DELAY: Duration = Duration.ofMinutes(10)
        val EXPIRES_AFTER: Duration = Duration.ofHours(23)
    }
}
