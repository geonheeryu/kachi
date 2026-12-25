package me.rgunny.kachi.notification.application.service

import java.time.Clock
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import me.rgunny.kachi.notification.application.port.inbound.dispatch.RepublishStalledNotificationUseCase
import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.RepublishStalledNotificationResult
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRepublishPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotification
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotificationCursor
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationEventSerializer
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationDispatchMessage
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import org.slf4j.LoggerFactory

/**
 * 멈춘 알림을 `REQUESTED`로 되돌려 다시 발행하고, 기한을 넘긴 알림을 `DEAD`로 끝내는 application service.
 */
class RepublishStalledNotificationService(
    private val republishPersistencePort: NotificationRepublishPersistencePort,
    private val eventSerializer: NotificationEventSerializer,
    private val policy: RepublishStalledNotificationPolicy,
    private val clock: Clock,
) : RepublishStalledNotificationUseCase {

    override suspend fun republishStalled(): RepublishStalledNotificationResult {
        val tickStartedAt = Instant.now(clock)
        val enteredBefore = tickStartedAt.minus(policy.backoff.baseDelay)
        val outcomes = mutableListOf<RepublishOutcome>()
        var cursor: StalledNotificationCursor? = null
        var scanned = 0
        var changed = 0

        // 1. 아직 때가 되지 않은 알림이 앞을 채워도 뒤의 알림에 닿도록, 바꾼 수가 상한에 닿을 때까지 이어서 조회한다.
        while (scanned < policy.scanLimit) {
            val limit = minOf(policy.batchSize, policy.scanLimit - scanned)
            val page = republishPersistencePort.findStalled(enteredBefore, cursor, limit)

            // 2. 알림마다 따로 저장한다. 주기가 길어져도 기한을 어기지 않게 시각을 알림마다 읽는다.
            for (stalled in page) {
                val outcome = handle(stalled, Instant.now(clock))
                outcomes += outcome
                if (outcome.changed) {
                    changed += 1
                }
                if (changed == policy.batchSize) {
                    return resultOf(outcomes, scanLimitReached = false, tickStartedAt)
                }
            }

            if (page.size < limit) {
                return resultOf(outcomes, scanLimitReached = false, tickStartedAt)
            }
            scanned += page.size
            cursor = StalledNotificationCursor.after(page.last().notification)
        }

        return resultOf(outcomes, scanLimitReached = true, tickStartedAt)
    }

    /**
     * 알림 하나의 예외를 결과로 바꾸는 함수.
     *
     * 예외를 던지면 조회 순서가 앞선 그 알림이 매 주기 뒤의 알림을 막는다.
     */
    private suspend fun handle(stalled: StalledNotification, now: Instant): RepublishOutcome {
        return try {
            republishOrExpire(stalled, now)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (exception: Exception) {
            log.warn(
                "stalled notification handling failed notificationId={} status={}",
                stalled.notification.id.id,
                stalled.notification.status,
                exception,
            )
            RepublishOutcome.FAILED
        }
    }

    private suspend fun republishOrExpire(stalled: StalledNotification, now: Instant): RepublishOutcome {
        val notification = stalled.notification
        val outbox = stalled.unpublishedOutbox

        // 1. 발행을 기다리거나 발행 중인 outbox가 있으면 그 outbox가 메시지를 만든다.
        if (outbox != null && outbox.outboxStatus != NotificationOutboxStatus.DEAD) {
            return RepublishOutcome.WAITING
        }

        // 2. 방금 발행한 메시지는 기한과 무관하게 worker가 받기를 기다린다.
        if (now.isBefore(stalled.stalledSince.plus(policy.backoff.baseDelay))) {
            return RepublishOutcome.WAITING
        }

        // 3. 기한을 넘긴 알림은 늘어난 간격과 무관하게 끝낸다.
        if (!now.isBefore(notification.requestedAt.plus(policy.expiresAfter))) {
            return expire(notification, now)
        }

        // 4. 재발행을 되풀이한 알림은 늘어난 간격만큼 기다린다.
        val delay = policy.backoff.delay(stalled.republishCount + 1)
        if (now.isBefore(stalled.stalledSince.plus(delay))) {
            return RepublishOutcome.WAITING
        }

        return republish(stalled, now)
    }

    private suspend fun republish(
        stalled: StalledNotification,
        now: Instant,
    ): RepublishOutcome {
        val notification = stalled.notification
        val requested = notification.republishToRequested(now, REPUBLISH_REASON)
        val outbox = stalled.unpublishedOutbox?.recoverToPending(now) ?: newOutbox(requested, now)

        if (!republishPersistencePort.saveRequested(requested, previous = notification, outbox = outbox)) {
            return RepublishOutcome.CONFLICTED
        }
        log.warn(
            "stalled notification republished notificationId={} channel={} from={} stalledSince={}",
            notification.id.id,
            notification.channel,
            notification.status,
            stalled.stalledSince,
        )
        return RepublishOutcome.REPUBLISHED
    }

    private suspend fun expire(notification: Notification, now: Instant): RepublishOutcome {
        val expired = notification.expireToDead(now, EXPIRED_REASON)

        if (!republishPersistencePort.saveExpired(expired, previous = notification)) {
            return RepublishOutcome.CONFLICTED
        }
        log.warn(
            "stalled notification expired notificationId={} channel={} from={} requestedAt={}",
            notification.id.id,
            notification.channel,
            notification.status,
            notification.requestedAt,
        )
        return RepublishOutcome.EXPIRED
    }

    private fun newOutbox(notification: Notification, now: Instant): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = notification.id,
            topic = policy.dispatchTopic,
            partitionKey = notification.recipientId,
            eventPayload = eventSerializer.serializeDispatch(NotificationDispatchMessage.from(notification)),
            now = now,
        )
    }

    private fun resultOf(
        outcomes: List<RepublishOutcome>,
        scanLimitReached: Boolean,
        tickStartedAt: Instant,
    ): RepublishStalledNotificationResult {
        return RepublishStalledNotificationResult(
            republished = outcomes.count { it == RepublishOutcome.REPUBLISHED },
            expired = outcomes.count { it == RepublishOutcome.EXPIRED },
            waiting = outcomes.count { it == RepublishOutcome.WAITING },
            conflicted = outcomes.count { it == RepublishOutcome.CONFLICTED },
            failed = outcomes.count { it == RepublishOutcome.FAILED },
            scanLimitReached = scanLimitReached,
            tickedAt = tickStartedAt,
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(RepublishStalledNotificationService::class.java)
        const val REPUBLISH_REASON = "republish-stalled"
        const val EXPIRED_REASON = "republish-expired"
    }
}
