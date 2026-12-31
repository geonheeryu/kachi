package me.rgunny.kachi.notification.application.service

import me.rgunny.kachi.notification.domain.retry.RetryPolicy
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.fake.FakeDispatchPublisher
import me.rgunny.kachi.notification.fake.FakeOutboxPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.CLOCK
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DISPATCH_TOPIC
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import me.rgunny.kachi.notification.support.MutableClock
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@DisplayName("PublishNotificationDispatchService")
class PublishNotificationDispatchServiceTest {
    private val now = NOW

    @Test
    @DisplayName("publishable outbox 발행 성공 시 claim 조건으로 outbox를 발행 완료로 확정한다")
    fun publishPending() = runSuspend {
        val outbox = outbox()
        val outboxPersistence = FakeOutboxPersistencePort(publishable = listOf(outbox))
        val publisher = FakeDispatchPublisher()
        val service = service(outboxPersistence, publisher)

        val result = service.publishPending()

        assertEquals(1, result.processed)
        assertEquals(1, result.published)
        assertEquals(0, result.failed)
        assertEquals(NotificationOutboxStatus.PUBLISHED, outboxPersistence.saved.last().outboxStatus)
        assertEquals(listOf(now to "publisher-1"), outboxPersistence.finalizeExpectedClaims)
        assertEquals(1, publisher.publishCount)
    }

    @Test
    @DisplayName("publishable outbox claim에 실패하면 처리하지 않는다")
    fun skipWhenClaimFails() = runSuspend {
        val outbox = outbox()
        val outboxPersistence = FakeOutboxPersistencePort(
            publishable = listOf(outbox),
            claimEnabled = false,
        )
        val publisher = FakeDispatchPublisher()
        val service = service(outboxPersistence, publisher)

        val result = service.publishPending()

        assertEquals(0, result.processed)
        assertEquals(0, result.published)
        assertEquals(0, result.failed)
        assertEquals(0, publisher.publishCount)
        assertTrue(outboxPersistence.saved.isEmpty())
    }

    @Test
    @DisplayName("publisher 예외는 claim 조건으로 outbox retry로 확정한다")
    fun publishFailure() = runSuspend {
        val outbox = outbox()
        val outboxPersistence = FakeOutboxPersistencePort(publishable = listOf(outbox))
        val publisher = FakeDispatchPublisher(failure = IllegalStateException("broker-down"))
        val service = service(outboxPersistence, publisher)

        val result = service.publishPending()

        assertEquals(1, result.processed)
        assertEquals(0, result.published)
        assertEquals(1, result.failed)
        assertEquals(NotificationOutboxStatus.PENDING, outboxPersistence.saved.last().outboxStatus)
        assertEquals(1, outboxPersistence.saved.last().retryCount)
        assertEquals("broker-down", outboxPersistence.saved.last().lastError)
        assertEquals(listOf(now to "publisher-1"), outboxPersistence.finalizeExpectedClaims)
    }

    @Test
    @DisplayName("stale PUBLISHING outbox는 회수 대상 행의 claim 조건으로 timeout 실패를 확정해 재시도 대상에 포함한다")
    fun recoverStalePublishing() = runSuspend {
        val staleOutbox = outbox().markPublishing(now.minusSeconds(60), "publisher-old")
        val outboxPersistence = FakeOutboxPersistencePort(stale = listOf(staleOutbox))
        val service = service(outboxPersistence, FakeDispatchPublisher())

        val result = service.publishPending()

        assertEquals(1, result.processed)
        assertEquals(0, result.published)
        assertEquals(1, result.failed)
        assertEquals(NotificationOutboxStatus.PENDING, outboxPersistence.saved.last().outboxStatus)
        assertEquals("publishing-timeout", outboxPersistence.saved.last().lastError)
        assertEquals(listOf(now.minusSeconds(60) to "publisher-old"), outboxPersistence.finalizeExpectedClaims)
    }

    @Test
    @DisplayName("발행하는 사이 다른 tick이 회수해 claim이 바뀌면 발행 결과를 버리고 집계에서 뺀다")
    fun discardPublishResultWhenClaimLost() = runSuspend {
        val outbox = outbox()
        val outboxPersistence = FakeOutboxPersistencePort(publishable = listOf(outbox))
        val publisher = FakeDispatchPublisher(
            // 발행이 길어지는 사이 다음 tick이 timeout으로 회수하고 다른 publisher가 다시 claim한 상태
            onPublish = { outboxPersistence.replaceStored(outbox.markPublishing(now.plusSeconds(1), "publisher-2")) },
        )
        val service = service(outboxPersistence, publisher)

        val result = service.publishPending()

        assertEquals(1, result.processed)
        assertEquals(0, result.published)
        assertEquals(0, result.failed)
        assertTrue(outboxPersistence.saved.isEmpty())
    }

    @Test
    @DisplayName("발행에 실패하는 사이 다른 tick이 회수해 claim이 바뀌면 실패 결과를 버리고 집계에서 뺀다")
    fun discardPublishFailureWhenClaimLost() = runSuspend {
        val outbox = outbox()
        val outboxPersistence = FakeOutboxPersistencePort(publishable = listOf(outbox))
        val publisher = FakeDispatchPublisher(
            failure = IllegalStateException("broker-down"),
            // 발행이 길어지는 사이 다음 tick이 timeout으로 회수하고 다른 publisher가 다시 claim한 상태
            onPublish = { outboxPersistence.replaceStored(outbox.markPublishing(now.plusSeconds(1), "publisher-2")) },
        )
        val service = service(outboxPersistence, publisher)

        val result = service.publishPending()

        assertEquals(1, result.processed)
        assertEquals(0, result.published)
        assertEquals(0, result.failed)
        assertTrue(outboxPersistence.saved.isEmpty())
        assertEquals(listOf(now to "publisher-1"), outboxPersistence.finalizeExpectedClaims)
    }

    @Test
    @DisplayName("회수하는 사이 원래 publisher가 결과를 확정했으면 stale 회수를 반영하지 않는다")
    fun discardStaleRecoveryWhenClaimLost() = runSuspend {
        val pendingOutbox = outbox()
        val staleOutbox = pendingOutbox.markPublishing(now.minusSeconds(60), "publisher-old")
        val outboxPersistence = FakeOutboxPersistencePort(stale = listOf(staleOutbox))
        // 회수를 결정한 뒤 저장하기 전에 원래 publisher가 결과를 확정해 PENDING으로 돌아간 상태
        outboxPersistence.replaceStored(pendingOutbox)
        val service = service(outboxPersistence, FakeDispatchPublisher())

        val result = service.publishPending()

        assertEquals(0, result.processed)
        assertEquals(0, result.published)
        assertEquals(0, result.failed)
        assertTrue(outboxPersistence.saved.isEmpty())
    }

    @Test
    @DisplayName("publisher 실패가 retry 한도에 도달하면 outbox는 DEAD가 된다")
    fun publishFailureExhausted() = runSuspend {
        val outbox = outbox()
        val outboxPersistence = FakeOutboxPersistencePort(publishable = listOf(outbox))
        val publisher = FakeDispatchPublisher(failure = IllegalStateException("broker-down"))
        val service = service(
            outboxPersistence = outboxPersistence,
            publisher = publisher,
            maxAttempts = 1,
        )

        val result = service.publishPending()

        assertEquals(1, result.failed)
        assertEquals(NotificationOutboxStatus.DEAD, outboxPersistence.saved.last().outboxStatus)
    }

    @Test
    @DisplayName("앞 행의 발행이 오래 걸려도 다음 행은 claim한 때의 시각으로 점유한다")
    fun claimEachRowAtItsOwnTime() = runSuspend {
        val clock = MutableClock(now)
        val publishTime = Duration.ofSeconds(31)
        val outboxPersistence = FakeOutboxPersistencePort(publishable = listOf(outbox(), outbox()))
        val publisher = FakeDispatchPublisher(onPublish = { clock.advance(publishTime) })

        val result = service(outboxPersistence, publisher, clock = clock).publishPending()

        val firstDone = now.plus(publishTime)
        assertEquals(listOf(now to "publisher-1", firstDone to "publisher-1"), outboxPersistence.finalizeExpectedClaims)
        assertEquals(firstDone, outboxPersistence.saved.first().publishedAt)
        assertEquals(firstDone.plus(publishTime), result.publishTickCompletedAt)
    }

    @Test
    @DisplayName("다음 차례는 발행이 실패로 끝난 시각부터 센다")
    fun scheduleRetryFromFailureTime() = runSuspend {
        val clock = MutableClock(now)
        val publishTime = Duration.ofSeconds(31)
        val outboxPersistence = FakeOutboxPersistencePort(publishable = listOf(outbox()))
        val publisher = FakeDispatchPublisher(
            failure = IllegalStateException("broker-down"),
            onPublish = { clock.advance(publishTime) },
        )

        service(outboxPersistence, publisher, clock = clock).publishPending()

        assertEquals(now.plus(publishTime).plusSeconds(10), outboxPersistence.saved.single().nextRetryAt)
    }

    private fun service(
        outboxPersistence: FakeOutboxPersistencePort,
        publisher: FakeDispatchPublisher,
        maxAttempts: Int = 3,
        clock: Clock = CLOCK,
    ): PublishNotificationDispatchService {
        return PublishNotificationDispatchService(
            outboxPersistencePort = outboxPersistence,
            dispatchPublisher = publisher,
            policy = OutboxPublishPolicy(
                batchSize = 10,
                publisherId = "publisher-1",
                retryPolicy = RetryPolicy(
                    maxAttempts = maxAttempts,
                    baseDelay = Duration.ofSeconds(10),
                    maxDelay = Duration.ofMinutes(1),
                ),
                publishingVisibilityTimeout = Duration.ofSeconds(30),
            ),
            clock = clock,
        )
    }

    private fun outbox(): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = NotificationId.newId(),
            topic = DISPATCH_TOPIC,
            partitionKey = RECIPIENT_ID,
            eventPayload = "{}",
            now = now.minusSeconds(10),
        )
    }
}
