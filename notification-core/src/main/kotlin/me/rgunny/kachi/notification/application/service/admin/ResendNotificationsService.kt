package me.rgunny.kachi.notification.application.service.admin

import java.time.Duration
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import me.rgunny.kachi.notification.application.port.inbound.admin.ResendNotificationUseCase
import me.rgunny.kachi.notification.application.port.inbound.admin.ResendNotificationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendAccepted
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendCountMismatched
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotAttempted
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationsCommand
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationsResult
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendOutcome
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendOutcomeUnknown
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendTarget
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendTargetNotFound
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationPersistencePort
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.exception.NotificationNotFoundException
import me.rgunny.kachi.notification.exception.NotificationResendCountMismatchException
import org.slf4j.LoggerFactory

/**
 * 고른 알림을 차례로 접수하고 같은 수신자의 발행 시각을 띄우는 application service.
 */
class ResendNotificationsService(
    private val notificationPersistencePort: NotificationPersistencePort,
    private val resendNotificationUseCase: ResendNotificationUseCase,
    private val policy: ResendNotificationsPolicy,
) : ResendNotificationsUseCase {

    override suspend fun resend(command: ResendNotificationsCommand, adminId: UUID): ResendNotificationsResult {
        val outcomes = mutableListOf<ResendOutcome>()
        val accepted = mutableListOf<Notification>()

        for (target in command.targets) {
            outcomes += if (outcomes.lastOrNull().stopsRest()) {
                ResendNotAttempted(target.notificationId)
            } else {
                resendTarget(target, command.reason, adminId, accepted)
            }
        }

        return ResendNotificationsResult(outcomes)
    }

    private suspend fun resendTarget(
        target: ResendTarget,
        reason: String,
        adminId: UUID,
        accepted: MutableList<Notification>,
    ): ResendOutcome {
        return try {
            // 1. 발행 시각을 정할 수신자와 채널을 읽는다.
            val notification = notificationPersistencePort.findById(target.notificationId)
                ?: return ResendTargetNotFound(target.notificationId)

            // 2. 앞서 접수한 같은 수신자의 알림 수만큼 발행을 미뤄 접수한다.
            val result = resendNotificationUseCase.resend(
                command = ResendNotificationCommand(
                    notificationId = target.notificationId,
                    seenResendCount = target.seenResendCount,
                    reason = reason,
                    publishDelay = publishDelay(notification, accepted),
                ),
                adminId = adminId,
            )
            accepted += notification

            ResendAccepted(
                originalId = result.originalId,
                notificationId = result.notificationId,
                resendCount = result.resendCount,
            )
        } catch (_: NotificationNotFoundException) {
            ResendTargetNotFound(target.notificationId)
        } catch (exception: NotificationResendCountMismatchException) {
            ResendCountMismatched(target.notificationId, exception.currentResendCount)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            warnUnknownOutcome(target, exception)
            ResendOutcomeUnknown(target.notificationId)
        }
    }

    private fun ResendOutcome?.stopsRest(): Boolean {
        return this is ResendOutcomeUnknown || this is ResendNotAttempted
    }

    private fun publishDelay(notification: Notification, accepted: List<Notification>): Duration {
        val ahead = accepted.count {
            it.recipientId == notification.recipientId && it.channel == notification.channel
        }

        return policy.publishInterval.multipliedBy(ahead.toLong())
    }

    private fun warnUnknownOutcome(target: ResendTarget, exception: Exception) {
        log.warn(
            "notification resend outcome unknown. rest of the request is not attempted notificationId={}",
            target.notificationId.id,
            exception,
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(ResendNotificationsService::class.java)
    }
}
