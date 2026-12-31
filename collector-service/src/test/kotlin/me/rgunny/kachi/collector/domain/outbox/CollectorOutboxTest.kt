package me.rgunny.kachi.collector.domain.outbox

import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@DisplayName("CollectorOutbox")
class CollectorOutboxTest {
    private val now = CollectorTestFixture.NOW
    private val later = now.plus(Duration.ofSeconds(30))
    // 전이 결과만 보는 테스트라 backoff를 결정적으로 두려고 jitter를 끈다. jitter 자체는 CollectorOutboxRetryPolicyTest가 본다.
    private val retryPolicy = CollectorOutboxRetryPolicy(
        baseDelay = Duration.ofSeconds(1),
        maxDelay = Duration.ofMinutes(1),
        multiplier = 2.0,
        jitterRatio = 0.0
    )

    @Nested
    @DisplayName("create()")
    inner class Create {

        @Test
        @DisplayName("발행 대기 상태로 생성한다")
        fun createAsPending() {
            val outbox = CollectorTestFixture.outbox()

            assertEquals(CollectorOutboxEventType.NEWS_COLLECTED, outbox.eventType)
            assertEquals(CollectorTestFixture.OUTBOX_EVENT_KEY, outbox.eventKey)
            assertEquals(CollectorTestFixture.OUTBOX_EVENT_KEY, outbox.partitionKey)
            assertEquals(CollectorTestFixture.OUTBOX_PAYLOAD, outbox.payload)
            assertEquals(CollectorOutboxStatus.PENDING, outbox.status)
            assertEquals(0, outbox.retryCount)
            // 생성 즉시 발행 대상이라 첫 tick이 바로 집어갈 수 있어야 한다.
            assertEquals(now, outbox.nextRetryAt)
            assertNull(outbox.lastError)
            assertNull(outbox.publishedAt)
            assertNull(outbox.claim)
            assertEquals(now, outbox.createdAt)
            assertEquals(now, outbox.updatedAt)
        }

        @Test
        @DisplayName("키와 payload가 비어 있으면 생성할 수 없다")
        fun rejectBlankKeysAndPayload() {
            assertFailsWith<IllegalArgumentException> { CollectorTestFixture.outbox(eventKey = " ") }
            assertFailsWith<IllegalArgumentException> { CollectorTestFixture.outbox(partitionKey = " ") }
            assertFailsWith<IllegalArgumentException> { CollectorTestFixture.outbox(payload = " ") }
        }
    }

    @Nested
    @DisplayName("markPublishing()")
    inner class MarkPublishing {

        @Test
        @DisplayName("발행을 시작하며 소유권을 잡는다")
        fun claimOwnership() {
            val pending = CollectorTestFixture.outbox()

            val publishing = pending.markPublishing(now = later, claimedBy = "relay-1")

            assertEquals(CollectorOutboxStatus.PUBLISHING, publishing.status)
            assertEquals(CollectorOutboxClaim(claimedBy = "relay-1", claimedAt = later), publishing.claim)
            assertEquals(later, publishing.updatedAt)
            // 불변이므로 원본은 그대로다.
            assertEquals(CollectorOutboxStatus.PENDING, pending.status)
            assertNull(pending.claim)
        }

        @ParameterizedTest
        @EnumSource(value = CollectorOutboxStatus::class, mode = EnumSource.Mode.EXCLUDE, names = ["PENDING"])
        @DisplayName("PENDING이 아니면 발행을 시작할 수 없다")
        fun rejectNonPending(status: CollectorOutboxStatus) {
            assertFailsWith<IllegalStateException> {
                restored(status).markPublishing(now = later, claimedBy = "relay-1")
            }
        }

        @Test
        @DisplayName("소유자가 비어 있으면 발행을 시작할 수 없다")
        fun rejectBlankClaimedBy() {
            assertFailsWith<IllegalArgumentException> {
                CollectorTestFixture.outbox().markPublishing(now = later, claimedBy = " ")
            }
        }
    }

    @Nested
    @DisplayName("markPublished()")
    inner class MarkPublished {

        @Test
        @DisplayName("발행에 성공하면 소유권을 놓고 종료 상태가 된다")
        fun publish() {
            val publishing = CollectorTestFixture.outbox().markPublishing(now = now, claimedBy = "relay-1")

            val published = publishing.markPublished(later)

            assertEquals(CollectorOutboxStatus.PUBLISHED, published.status)
            assertEquals(later, published.publishedAt)
            assertNull(published.lastError)
            assertNull(published.claim)
            assertEquals(later, published.updatedAt)
        }

        @ParameterizedTest
        @EnumSource(value = CollectorOutboxStatus::class, mode = EnumSource.Mode.EXCLUDE, names = ["PUBLISHING"])
        @DisplayName("PUBLISHING이 아니면 발행 완료할 수 없다")
        fun rejectNonPublishing(status: CollectorOutboxStatus) {
            assertFailsWith<IllegalStateException> {
                restored(status).markPublished(later)
            }
        }
    }

    @Nested
    @DisplayName("recordFailure()")
    inner class RecordFailure {

        @Test
        @DisplayName("backoff 뒤 다시 발행 대상이 된다")
        fun retryWithBackoff() {
            val publishing = CollectorTestFixture.outbox().markPublishing(now = now, claimedBy = "relay-1")

            val failed = publishing.recordFailure("broker timeout", retryPolicy, later)

            assertEquals(CollectorOutboxStatus.PENDING, failed.status)
            assertEquals(1, failed.retryCount)
            assertEquals(later.plus(retryPolicy.backoff(1)), failed.nextRetryAt)
            assertEquals("broker timeout", failed.lastError)
            assertNull(failed.claim)
            assertEquals(later, failed.updatedAt)
        }

        @Test
        @DisplayName("몇 번을 실패했어도 maxDelay 뒤 다시 발행 대상이 된다")
        fun retryAfterManyFailures() {
            val publishing = restored(CollectorOutboxStatus.PUBLISHING, retryCount = 1_000)

            val failed = publishing.recordFailure("broker timeout", retryPolicy, later)

            assertEquals(CollectorOutboxStatus.PENDING, failed.status)
            assertEquals(1_001, failed.retryCount)
            assertEquals(later.plus(retryPolicy.maxDelay), failed.nextRetryAt)
        }

        @ParameterizedTest
        @EnumSource(value = CollectorOutboxStatus::class, mode = EnumSource.Mode.EXCLUDE, names = ["PUBLISHING"])
        @DisplayName("PUBLISHING이 아니면 실패를 기록할 수 없다")
        fun rejectNonPublishing(status: CollectorOutboxStatus) {
            assertFailsWith<IllegalStateException> {
                restored(status).recordFailure("broker timeout", retryPolicy, later)
            }
        }

        @Test
        @DisplayName("사유가 비어 있으면 실패를 기록할 수 없다")
        fun rejectBlankReason() {
            assertFailsWith<IllegalArgumentException> {
                restored(CollectorOutboxStatus.PUBLISHING).recordFailure(" ", retryPolicy, later)
            }
        }
    }

    @Nested
    @DisplayName("markDead()")
    inner class MarkDead {

        @Test
        @DisplayName("재시도해도 소용없는 실패는 DEAD로 보낸다")
        fun deadOnPermanentFailure() {
            val publishing = restored(CollectorOutboxStatus.PUBLISHING, retryCount = 1)

            val dead = publishing.markDead("payload too large", later)

            assertEquals(CollectorOutboxStatus.DEAD, dead.status)
            assertEquals(1, dead.retryCount)
            assertEquals("payload too large", dead.lastError)
            assertNull(dead.claim)
            assertEquals(later, dead.updatedAt)
        }

        @ParameterizedTest
        @EnumSource(value = CollectorOutboxStatus::class, mode = EnumSource.Mode.EXCLUDE, names = ["PUBLISHING"])
        @DisplayName("PUBLISHING이 아니면 DEAD로 보낼 수 없다")
        fun rejectNonPublishing(status: CollectorOutboxStatus) {
            assertFailsWith<IllegalStateException> {
                restored(status).markDead("payload too large", later)
            }
        }

        @Test
        @DisplayName("사유가 비어 있으면 DEAD로 보낼 수 없다")
        fun rejectBlankReason() {
            assertFailsWith<IllegalArgumentException> {
                restored(CollectorOutboxStatus.PUBLISHING).markDead(" ", later)
            }
        }
    }

    @Nested
    @DisplayName("recoverToPending()")
    inner class RecoverToPending {

        @Test
        @DisplayName("운영자 복구는 재시도 누적까지 초기화한다")
        fun recover() {
            val dead = restored(CollectorOutboxStatus.DEAD, retryCount = 3, lastError = "broker timeout")

            val recovered = dead.recoverToPending(later)

            assertEquals(CollectorOutboxStatus.PENDING, recovered.status)
            assertEquals(0, recovered.retryCount)
            assertEquals(later, recovered.nextRetryAt)
            assertNull(recovered.lastError)
            assertNull(recovered.publishedAt)
            assertNull(recovered.claim)
        }

        @ParameterizedTest
        @EnumSource(value = CollectorOutboxStatus::class, mode = EnumSource.Mode.EXCLUDE, names = ["DEAD"])
        @DisplayName("DEAD가 아니면 복구할 수 없다")
        fun rejectNonDead(status: CollectorOutboxStatus) {
            assertFailsWith<IllegalStateException> {
                restored(status).recoverToPending(later)
            }
        }
    }

    @Nested
    @DisplayName("restore()")
    inner class Restore {

        @Test
        @DisplayName("claim은 PUBLISHING 상태와 함께만 존재한다")
        fun rejectClaimStatusMismatch() {
            assertFailsWith<IllegalArgumentException> {
                restore(status = CollectorOutboxStatus.PUBLISHING, claim = null)
            }
            assertFailsWith<IllegalArgumentException> {
                restore(status = CollectorOutboxStatus.PENDING, claim = CollectorOutboxClaim("relay-1", now))
            }
        }

        @Test
        @DisplayName("PUBLISHED는 발행 시각을 가져야 한다")
        fun rejectPublishedWithoutPublishedAt() {
            assertFailsWith<IllegalArgumentException> {
                restore(status = CollectorOutboxStatus.PUBLISHED, publishedAt = null)
            }
        }

        @Test
        @DisplayName("필드 값이 유효하지 않으면 복원할 수 없다")
        fun rejectInvalidFields() {
            assertFailsWith<IllegalArgumentException> { restore(retryCount = -1) }
            assertFailsWith<IllegalArgumentException> { restore(lastError = " ") }
            assertFailsWith<IllegalArgumentException> { restore(eventKey = " ") }
            assertFailsWith<IllegalArgumentException> { restore(partitionKey = " ") }
            assertFailsWith<IllegalArgumentException> { restore(payload = " ") }
        }

        @Test
        @DisplayName("복원한 outbox도 상태 전이를 이어갈 수 있다")
        fun transitionAfterRestore() {
            val publishing = restored(CollectorOutboxStatus.PUBLISHING)

            val published = publishing.markPublished(later)

            assertEquals(CollectorOutboxStatus.PUBLISHED, published.status)
            assertNotNull(published.publishedAt)
        }
    }

    private fun restored(
        status: CollectorOutboxStatus,
        retryCount: Int = 0,
        lastError: String? = null
    ): CollectorOutbox {
        return restore(
            status = status,
            retryCount = retryCount,
            lastError = lastError,
            publishedAt = if (status == CollectorOutboxStatus.PUBLISHED) now else null,
            claim = if (status == CollectorOutboxStatus.PUBLISHING) CollectorOutboxClaim("relay-1", now) else null
        )
    }

    private fun restore(
        eventKey: String = CollectorTestFixture.OUTBOX_EVENT_KEY,
        partitionKey: String = "NVIDIA",
        payload: String = CollectorTestFixture.OUTBOX_PAYLOAD,
        status: CollectorOutboxStatus = CollectorOutboxStatus.PENDING,
        retryCount: Int = 0,
        nextRetryAt: Instant = now,
        lastError: String? = null,
        publishedAt: Instant? = null,
        claim: CollectorOutboxClaim? = null
    ): CollectorOutbox {
        return CollectorOutbox.restore(
            id = CollectorOutboxId.newId(),
            eventType = CollectorOutboxEventType.NEWS_COLLECTED,
            eventKey = eventKey,
            partitionKey = partitionKey,
            payload = payload,
            status = status,
            retryCount = retryCount,
            nextRetryAt = nextRetryAt,
            lastError = lastError,
            publishedAt = publishedAt,
            claim = claim,
            createdAt = now,
            updatedAt = now
        )
    }
}
