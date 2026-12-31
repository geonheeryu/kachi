package me.rgunny.kachi.collector.application.service.outbox

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.application.exception.CollectorOutboxErrorCode
import me.rgunny.kachi.collector.application.exception.CollectorOutboxPublishException
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxClaim
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus
import me.rgunny.kachi.collector.fake.FakeCollectorOutboxPersistencePort
import me.rgunny.kachi.collector.fake.FakeCollectorOutboxPublisherPort
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import me.rgunny.kachi.collector.support.MutableClock
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@DisplayName("RelayCollectorOutboxService")
class RelayCollectorOutboxServiceTest {
    private val persistencePort = FakeCollectorOutboxPersistencePort()
    private val publisherPort = FakeCollectorOutboxPublisherPort()

    @Test
    @DisplayName("발행할 차례가 된 행을 소유권을 잡아 발행하고 발행 완료로 확정한다")
    fun publishPendingOutbox() = runBlocking {
        persistencePort.store(CollectorTestFixture.restoredOutbox())

        val result = relay()

        assertEquals(1, publisherPort.published.size)
        assertEquals(1, result.processed)
        assertEquals(1, result.published)

        val (finalized, expectedClaim) = persistencePort.finalizeCalls.single()
        assertEquals(CollectorOutboxStatus.PUBLISHED, finalized.status)
        assertEquals(CollectorTestFixture.NOW, finalized.publishedAt)
        assertEquals(claimOf(publisherPort.published.single()), expectedClaim)
    }

    @Test
    @DisplayName("소유권 확정에는 저장소가 돌려준 점유 시각을 그대로 쓴다")
    fun finalizeWithStoredClaim() = runBlocking {
        // 밀리초보다 잘게 잡은 시각(저장소는 점유 시각을 밀리초로 자름)
        val now = CollectorTestFixture.NOW.plusNanos(123_456)
        persistencePort.store(CollectorTestFixture.restoredOutbox())

        relay(clock = Clock.fixed(now, ZoneOffset.UTC))

        assertEquals(CollectorTestFixture.NOW, persistencePort.finalizeCalls.single().second.claimedAt)
    }

    @Test
    @DisplayName("소유권을 잡을 때 이 인스턴스의 발행자 이름을 남긴다")
    fun claimWithPublisherId() = runBlocking {
        persistencePort.store(CollectorTestFixture.restoredOutbox())

        relay()

        assertEquals(CollectorTestFixture.RELAY_PUBLISHER_ID, persistencePort.claimCalls.single().second)
    }

    @Test
    @DisplayName("재시도할 수 있는 발행 실패는 다음 차례를 예약한다")
    fun scheduleRetryOnRetryableFailure() = runBlocking {
        persistencePort.store(CollectorTestFixture.restoredOutbox())
        publisherPort.failure = publishException(retryable = true)

        val result = relay()

        assertEquals(1, result.retried)
        assertEquals(0, result.published)

        val finalized = persistencePort.finalizeCalls.single().first
        assertEquals(CollectorOutboxStatus.PENDING, finalized.status)
        assertEquals(1, finalized.retryCount)
        assertEquals(CollectorTestFixture.NOW.plusSeconds(1), finalized.nextRetryAt)
    }

    @Test
    @DisplayName("재시도할 수 있는 발행 실패는 몇 번을 실패했어도 다시 예약한다")
    fun keepRetryingAfterManyFailures() = runBlocking {
        persistencePort.store(CollectorTestFixture.restoredOutbox(retryCount = 1_000))
        publisherPort.failure = publishException(retryable = true)

        val result = relay()

        assertEquals(0, result.dead)
        assertEquals(1, result.retried)

        val finalized = persistencePort.finalizeCalls.single().first
        assertEquals(CollectorOutboxStatus.PENDING, finalized.status)
        assertEquals(1_001, finalized.retryCount)
        assertEquals(CollectorTestFixture.NOW.plus(CollectorTestFixture.retryPolicy().maxDelay), finalized.nextRetryAt)
    }

    @Test
    @DisplayName("재시도해도 결과가 같은 발행 실패는 더 보내지 않고 남긴다")
    fun markDeadOnNonRetryableFailure() = runBlocking {
        persistencePort.store(CollectorTestFixture.restoredOutbox(retryCount = 2))
        publisherPort.failure = publishException(retryable = false)

        val result = relay()

        assertEquals(1, result.dead)

        val finalized = persistencePort.finalizeCalls.single().first
        assertEquals(CollectorOutboxStatus.DEAD, finalized.status)
        assertEquals(2, finalized.retryCount)
    }

    @Test
    @DisplayName("발행 예외가 아닌 실패는 원인을 알 수 없으므로 재시도 대상으로 본다")
    fun treatUnknownFailureAsRetryable() = runBlocking {
        persistencePort.store(CollectorTestFixture.restoredOutbox())
        publisherPort.failure = IllegalStateException("broker connection reset")

        val result = relay()

        assertEquals(1, result.retried)
        assertEquals(CollectorOutboxStatus.PENDING, persistencePort.finalizeCalls.single().first.status)
    }

    @Test
    @DisplayName("취소는 발행 실패가 아니므로 확정하지 않고 그대로 전파한다")
    fun propagateCancellation() {
        persistencePort.store(CollectorTestFixture.restoredOutbox())
        publisherPort.failure = CancellationException("relay cancelled")

        assertFailsWith<CancellationException> {
            runBlocking { relay() }
        }

        assertTrue(persistencePort.finalizeCalls.isEmpty())
    }

    @Test
    @DisplayName("다른 인스턴스가 먼저 가져간 행은 발행하지 않고 집계에도 넣지 않는다")
    fun skipOutboxClaimedByAnotherRelay() = runBlocking {
        persistencePort.store(CollectorTestFixture.restoredOutbox())
        persistencePort.claimResult = { null }

        val result = relay()

        assertTrue(publisherPort.published.isEmpty())
        assertEquals(0, result.processed)
    }

    @Test
    @DisplayName("발행 중에 멈춘 행은 원 소유자의 소유권으로 회수한다")
    fun recoverStalePublishingOutbox() = runBlocking {
        val stale = stalePublishing()
        persistencePort.store(stale)

        val result = relay()

        assertEquals(1, result.staleRecovered)
        assertEquals(1, result.processed)
        assertTrue(publisherPort.published.isEmpty())

        val (finalized, expectedClaim) = persistencePort.finalizeCalls.single()
        assertEquals(CollectorOutboxStatus.PENDING, finalized.status)
        assertEquals("publishing-timeout", finalized.lastError)
        assertEquals(claimOf(stale), expectedClaim)
    }

    @Test
    @DisplayName("몇 번을 실패한 행이어도 회수하면 다시 예약한다")
    fun rescheduleRecoveredOutboxAfterManyFailures() = runBlocking {
        persistencePort.store(stalePublishing(retryCount = 1_000))

        val result = relay()

        assertEquals(1, result.staleRecovered)
        assertEquals(0, result.dead)
        assertEquals(CollectorOutboxStatus.PENDING, persistencePort.finalizeCalls.single().first.status)
    }

    @Test
    @DisplayName("소유권을 잃은 행의 결과는 저장되지 않고 집계에서 빠진다")
    fun discardResultWhenClaimIsLost() = runBlocking {
        persistencePort.store(CollectorTestFixture.restoredOutbox())
        persistencePort.finalizeResult = false

        val result = relay()

        assertEquals(1, result.processed)
        assertEquals(0, result.published)
        assertEquals(0, result.retried)
        assertEquals(0, result.dead)
    }

    @Test
    @DisplayName("한 행의 저장소 실패는 그 행만 건너뛰고 나머지 행을 계속 처리한다")
    fun continueAfterRowFailure() = runBlocking {
        persistencePort.store(
            CollectorTestFixture.restoredOutbox(eventKey = "summary-1", createdAt = CollectorTestFixture.NOW.minusSeconds(2)),
            CollectorTestFixture.restoredOutbox(eventKey = "summary-2", createdAt = CollectorTestFixture.NOW.minusSeconds(1))
        )
        persistencePort.finalizeFailures.addAll(listOf(IllegalStateException("finalize failed"), null))

        val result = relay()

        assertEquals(2, result.processed)
        assertEquals(1, result.published)
        assertEquals(2, publisherPort.published.size)
    }

    @Test
    @DisplayName("조회에는 이번 tick의 시각과 batch 크기, 점유 만료 기준을 넘긴다")
    fun passQueryArguments() = runBlocking {
        val policy = CollectorTestFixture.relayPolicy(batchSize = 7, publishingVisibilityTimeout = Duration.ofSeconds(30))

        relay(policy = policy)

        assertEquals(listOf(CollectorTestFixture.NOW to 7), persistencePort.publishableCalls)
        assertEquals(listOf(CollectorTestFixture.NOW.minusSeconds(30) to 7), persistencePort.staleCalls)
    }

    @Test
    @DisplayName("앞 행의 발행이 오래 걸려도 다음 행은 소유권을 잡은 때의 시각으로 점유한다")
    fun claimEachRowAtItsOwnTime() = runBlocking {
        val clock = MutableClock()
        val publishTime = Duration.ofSeconds(61)
        persistencePort.store(
            CollectorTestFixture.restoredOutbox(eventKey = "news-1", createdAt = CollectorTestFixture.NOW.minusSeconds(2)),
            CollectorTestFixture.restoredOutbox(eventKey = "news-2", createdAt = CollectorTestFixture.NOW.minusSeconds(1))
        )
        publisherPort.onPublish = { clock.advance(publishTime) }

        relay(clock = clock)

        val firstDone = CollectorTestFixture.NOW.plus(publishTime)
        assertEquals(listOf(CollectorTestFixture.NOW, firstDone), publisherPort.published.map { claimOf(it).claimedAt })
        assertEquals(firstDone, persistencePort.finalizeCalls.first().first.publishedAt)
    }

    @Test
    @DisplayName("다음 차례는 발행이 실패로 끝난 시각부터 센다")
    fun scheduleRetryFromFailureTime() = runBlocking {
        val clock = MutableClock()
        val publishTime = Duration.ofSeconds(61)
        persistencePort.store(CollectorTestFixture.restoredOutbox())
        publisherPort.onPublish = { clock.advance(publishTime) }
        publisherPort.failure = publishException(retryable = true)

        relay(clock = clock)

        assertEquals(
            CollectorTestFixture.NOW.plus(publishTime).plusSeconds(1),
            persistencePort.finalizeCalls.single().first.nextRetryAt
        )
    }

    @Test
    @DisplayName("회수와 발행이 함께 있으면 회수를 먼저 처리한다")
    fun recoverStaleBeforePublishing() = runBlocking {
        persistencePort.store(stalePublishing(), CollectorTestFixture.restoredOutbox(eventKey = "summary-2"))

        relay()

        assertEquals(
            listOf(
                FakeCollectorOutboxPersistencePort.CALL_STALE,
                FakeCollectorOutboxPersistencePort.CALL_FINALIZE,
                FakeCollectorOutboxPersistencePort.CALL_PUBLISHABLE,
                FakeCollectorOutboxPersistencePort.CALL_CLAIM,
                FakeCollectorOutboxPersistencePort.CALL_FINALIZE
            ),
            persistencePort.callOrder
        )
    }

    @Test
    @DisplayName("다룰 행이 없으면 집계는 전부 0이다")
    fun returnEmptyResultWhenNothingToRelay() = runBlocking {
        val result = relay()

        assertEquals(0, result.processed)
        assertEquals(0, result.published)
        assertEquals(0, result.retried)
        assertEquals(0, result.dead)
        assertEquals(0, result.staleRecovered)
        assertEquals(CollectorTestFixture.NOW, result.completedAt)
    }

    @Test
    @DisplayName("실패 사유는 메시지를, 메시지가 없으면 예외 이름을, 이름도 없으면 고정값을 남긴다")
    fun recordFailureReason() = runBlocking {
        assertEquals("broker connection reset", reasonOf(IllegalStateException("broker connection reset")))
        assertEquals("IllegalStateException", reasonOf(IllegalStateException("   ")))
        assertEquals("publish-failed", reasonOf(object : RuntimeException() {}))
    }

    /**
     * 발행이 [error]로 실패했을 때 outbox에 남는 사유를 구하는 함수.
     */
    private suspend fun reasonOf(error: Throwable): String {
        val persistencePort = FakeCollectorOutboxPersistencePort()
        val publisherPort = FakeCollectorOutboxPublisherPort()
        persistencePort.store(CollectorTestFixture.restoredOutbox())
        publisherPort.failure = error

        serviceOf(persistencePort, publisherPort).relay()

        return persistencePort.finalizeCalls.single().first.lastError.orEmpty()
    }

    private suspend fun relay(
        clock: Clock = CollectorTestFixture.CLOCK,
        policy: CollectorOutboxRelayPolicy = CollectorTestFixture.relayPolicy()
    ) = serviceOf(persistencePort, publisherPort, clock, policy).relay()

    private fun serviceOf(
        persistencePort: FakeCollectorOutboxPersistencePort,
        publisherPort: FakeCollectorOutboxPublisherPort,
        clock: Clock = CollectorTestFixture.CLOCK,
        policy: CollectorOutboxRelayPolicy = CollectorTestFixture.relayPolicy()
    ): RelayCollectorOutboxService {
        return RelayCollectorOutboxService(
            outboxPersistencePort = persistencePort,
            publisherPort = publisherPort,
            policy = policy,
            clock = clock
        )
    }

    /**
     * 점유 만료 기준(60초)보다 오래 발행 중으로 남은 행을 만드는 함수.
     */
    private fun stalePublishing(retryCount: Int = 0, claimedAt: Instant = CollectorTestFixture.NOW.minusSeconds(120)): CollectorOutbox {
        return CollectorTestFixture.restoredOutbox(
            status = CollectorOutboxStatus.PUBLISHING,
            retryCount = retryCount,
            claim = CollectorOutboxClaim(claimedBy = "collector-service-1", claimedAt = claimedAt)
        )
    }

    private fun claimOf(outbox: CollectorOutbox): CollectorOutboxClaim {
        return requireNotNull(outbox.claim)
    }

    private fun publishException(retryable: Boolean): CollectorOutboxPublishException {
        return CollectorOutboxPublishException(
            errorCode = CollectorOutboxErrorCode.OUTBOX_PUBLISH_FAILED,
            retryable = retryable,
            detail = "broker unavailable"
        )
    }
}
