package me.rgunny.kachi.notification.application.service.resend

import java.time.Duration
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendAccepted
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendCountMismatched
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotAttempted
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotificationsCommand
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendOutcomeUnknown
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendTarget
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendTargetNotFound
import me.rgunny.kachi.notification.application.service.RequestNotificationPolicy
import me.rgunny.kachi.notification.application.service.admin.ResendNotificationService
import me.rgunny.kachi.notification.application.service.runSuspend
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.fake.FakeEventSerializer
import me.rgunny.kachi.notification.fake.FakeNotificationPersistencePort
import me.rgunny.kachi.notification.fake.FakeNotificationResendPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.CLOCK
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DEDUPE_TTL
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DISPATCH_TOPIC
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ORIGIN
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("ResendNotificationsService")
class ResendNotificationsServiceTest {

    private val notifications = FakeNotificationPersistencePort()
    private val resendPersistence = FakeNotificationResendPersistencePort(notifications)
    private val service = ResendNotificationsService(
        notificationPersistencePort = notifications,
        resendNotificationUseCase = ResendNotificationService(
            notificationPersistencePort = notifications,
            resendPersistencePort = resendPersistence,
            eventSerializer = FakeEventSerializer(),
            policy = RequestNotificationPolicy(dedupeTtl = DEDUPE_TTL, dispatchTopic = DISPATCH_TOPIC),
            clock = CLOCK,
        ),
        policy = ResendNotificationsPolicy(publishInterval = INTERVAL),
    )

    @Test
    @DisplayName("고른 순서대로 알림마다 결과를 돌려준다")
    fun resendInOrder() = runSuspend {
        val first = stored("request-1")
        val second = stored("request-2")

        val result = service.resend(command(second, first), ADMIN_ID)

        assertEquals(listOf(second.id, first.id), result.outcomes.map { it.originalId })
        val created = result.outcomes.map { assertIs<ResendAccepted>(it).notificationId }
        assertEquals(created, resendPersistence.outboxes.map { it.notificationId })
        assertEquals(listOf(second.id.id, first.id.id), resendPersistence.operations.map { it.targetId })
        assertEquals(setOf(REASON), resendPersistence.operations.map { it.reason }.toSet())
        assertEquals(setOf(ADMIN_ID), resendPersistence.operations.map { it.adminId }.toSet())
    }

    @Test
    @DisplayName("없는 알림과 횟수가 다른 알림을 건너뛰고 나머지를 접수한다")
    fun skipRejected() = runSuspend {
        val missing = NotificationId.newId()
        val changed = stored("request-1")
        val last = stored("request-2")
        service.resend(command(changed), ADMIN_ID)

        val result = service.resend(command(ResendTarget(missing, 0), target(changed), target(last)), ADMIN_ID)

        assertEquals(ResendTargetNotFound(missing), result.outcomes[0])
        assertEquals(ResendCountMismatched(changed.id, currentResendCount = 1), result.outcomes[1])
        assertEquals(1, assertIs<ResendAccepted>(result.outcomes[2]).resendCount)
        assertEquals(2, resendPersistence.outboxes.size)
    }

    @Test
    @DisplayName("저장하다 예외가 나면 그 알림은 결과를 모르고 뒤의 알림은 시도하지 않는다")
    fun stopWhenSaveFails() = runSuspend {
        val (first, second, third, fourth) = List(4) { stored("request-$it") }
        resendPersistence.beforeSave = {
            if (resendPersistence.outboxes.size == 1) throw IllegalStateException("store unavailable")
        }

        val result = service.resend(command(first, second, third, fourth), ADMIN_ID)

        assertIs<ResendAccepted>(result.outcomes[0])
        assertEquals(
            listOf(ResendOutcomeUnknown(second.id), ResendNotAttempted(third.id), ResendNotAttempted(fourth.id)),
            result.outcomes.drop(1),
        )
        assertEquals(emptySet(), notifications.readIds.toSet().intersect(setOf(third.id, fourth.id)))
    }

    @Test
    @DisplayName("알림을 읽다 예외가 나도 그 알림은 결과를 모르고 뒤의 알림은 시도하지 않는다")
    fun stopWhenReadFails() = runSuspend {
        val first = stored("request-1")
        val second = stored("request-2")
        notifications.unreadableId = first.id

        val result = service.resend(command(first, second), ADMIN_ID)

        assertEquals(listOf(ResendOutcomeUnknown(first.id), ResendNotAttempted(second.id)), result.outcomes)
        assertEquals(emptyList(), resendPersistence.outboxes)
    }

    @Test
    @DisplayName("취소되면 결과를 돌려주지 않고 취소를 던진다")
    fun propagateCancellation() {
        val notification = stored("request-1")
        resendPersistence.beforeSave = { throw CancellationException("cancelled") }

        assertFailsWith<CancellationException> {
            runSuspend { service.resend(command(notification), ADMIN_ID) }
        }
    }

    @Test
    @DisplayName("같은 수신자와 채널의 알림은 접수한 순서대로 발행 시각을 띄운다")
    fun spacePublishing() = runSuspend {
        val targets = List(3) { stored("request-$it") }

        service.resend(command(*targets.toTypedArray()), ADMIN_ID)

        assertEquals(listOf(NOW, NOW + INTERVAL, NOW + INTERVAL + INTERVAL), publishTimes())
    }

    @Test
    @DisplayName("거부된 알림은 발행 간격에 세지 않는다")
    fun ignoreRejectedInSpacing() = runSuspend {
        val first = stored("request-1")
        val changed = stored("request-2")
        val last = stored("request-3")

        service.resend(command(target(first), ResendTarget(changed.id, 1), target(last)), ADMIN_ID)

        assertEquals(listOf(NOW, NOW + INTERVAL), publishTimes())
    }

    @Test
    @DisplayName("수신자나 채널이 다르면 바로 발행한다")
    fun publishOtherRecipientsImmediately() = runSuspend {
        val slack = stored("request-1")
        val discord = stored("request-2", channel = NotificationChannel.DISCORD)
        val otherRecipient = stored("request-3", recipientId = "user-2")

        service.resend(command(slack, discord, otherRecipient), ADMIN_ID)

        assertEquals(listOf(NOW, NOW, NOW), publishTimes())
    }

    @Test
    @DisplayName("같은 알림이 두 번 들어 있으면 저장소를 부르지 않고 거부한다")
    fun rejectDuplicatedTarget() = runSuspend {
        val notification = stored("request-1")

        assertFailsWith<IllegalArgumentException> {
            service.resend(command(target(notification), ResendTarget(notification.id, 1)), ADMIN_ID)
        }

        assertEquals(emptyList(), notifications.readIds)
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 101])
    @DisplayName("한 번에 고른 알림이 1건에서 100건 사이가 아니면 거부한다")
    fun rejectTargetCount(count: Int) {
        assertFailsWith<IllegalArgumentException> { ResendNotificationsCommand(targets(count), REASON) }
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 100])
    @DisplayName("한 번에 1건에서 100건까지 고를 수 있다")
    fun acceptTargetCount(count: Int) {
        assertEquals(count, ResendNotificationsCommand(targets(count), REASON).targets.size)
    }

    @Test
    @DisplayName("고른 알림의 사유가 비었으면 저장소를 부르지 않고 거부한다")
    fun rejectBlankReason() = runSuspend {
        val notification = stored("request-1")

        assertFailsWith<IllegalArgumentException> {
            service.resend(ResendNotificationsCommand(listOf(target(notification)), reason = " "), ADMIN_ID)
        }

        assertEquals(emptyList(), notifications.readIds)
    }

    private fun publishTimes() = resendPersistence.outboxes.map { it.nextRetryAt }

    private fun command(vararg notifications: Notification): ResendNotificationsCommand {
        return ResendNotificationsCommand(notifications.map(::target), REASON)
    }

    private fun command(vararg targets: ResendTarget): ResendNotificationsCommand {
        return ResendNotificationsCommand(targets.toList(), REASON)
    }

    private fun target(notification: Notification) = ResendTarget(notification.id, notification.resendCount)

    private fun targets(count: Int) = List(count) { ResendTarget(NotificationId.newId(), 0) }

    private fun stored(
        requestId: String,
        recipientId: String = RECIPIENT_ID,
        channel: NotificationChannel = NotificationChannel.SLACK,
    ): Notification {
        return Notification.request(
            requestId = requestId,
            requester = REQUESTER,
            channel = channel,
            recipientId = recipientId,
            message = MESSAGE,
            origin = ORIGIN,
            now = NOW.minusSeconds(60),
        ).also(notifications::put)
    }

    private companion object {
        val INTERVAL: Duration = Duration.ofSeconds(2)
        const val REASON = "slack outage"
    }
}
