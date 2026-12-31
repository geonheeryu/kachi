package me.rgunny.kachi.ai.domain.story

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AiStory의 맡은 표시와 재시도")
class AiStoryClaimTest {

    private val now = AiTestFixture.NOW
    private val schedule = AiTestFixture.SCHEDULE
    private val retry = AiTestFixture.WORKER_POLICY.retry
    private val claim = AiTestFixture.summaryClaim()

    /** 요약할 시각이 된 미요약 3건의 story. */
    private fun dueStory(): AiStory {
        return AiTestFixture.aiStory()
            .accept(null, now, schedule, now)
            .accept(null, now, schedule, now)
    }

    @Test
    @DisplayName("요약할 시각이 되지 않았거나 다른 워커가 맡고 있는 story는 맡을 수 없고, 시한이 지나면 맡을 수 있다")
    fun claimOnlyDueAndFree() {
        val other = AiTestFixture.summaryClaim(token = AiTestFixture.NEWS_ID, expiresAt = claim.expiresAt.plusSeconds(60))

        assertFailsWith<IllegalStateException> { AiTestFixture.aiStory().claimBy(claim, now) }
        val due = dueStory()
        val claimed = due.claimBy(claim, now)
        assertFailsWith<IllegalStateException> { claimed.claimBy(other, claim.expiresAt.minusMillis(1)) }

        assertNull(due.claim)
        assertEquals(other, claimed.claimBy(other, claim.expiresAt).claim)
        assertEquals(due.version + 1, claimed.version)
    }

    @Test
    @DisplayName("맡은 사이에 붙은 기사는 맡은 표시를 지우지 않는다")
    fun keepClaimWhenArticleAttached() {
        val attached = dueStory().claimBy(claim, now).accept(null, now, schedule, now)

        assertEquals(claim, attached.claim)
    }

    @Test
    @DisplayName("일시 실패가 이어질 때마다 다음 시도를 늦추고, 그사이 붙은 기사가 이를 앞당기지 않는다")
    fun postponeWithGrowingDelay() {
        val claimed = dueStory().claimBy(claim, now)
        val first = claimed.postpone(retry, now)
        val later = now.plus(Duration.ofMinutes(1))
        val second = first.claimBy(AiTestFixture.summaryClaim(expiresAt = later.plusSeconds(1)), later).postpone(retry, later)

        assertEquals(claim, claimed.claim)
        assertEquals(0, claimed.retryAttempts)
        assertNull(first.claim)
        assertEquals(later, first.summaryDueAt)
        assertEquals(later, first.accept(null, now, schedule, now).summaryDueAt)
        assertEquals(later.plus(Duration.ofMinutes(2)), second.summaryDueAt)
        assertEquals(2, second.retryAttempts)
    }

    @Test
    @DisplayName("묶음 하나가 성공하면 시한을 늦추고 미룬 횟수를 비우며 version은 올리지 않는다")
    fun extendAfterProgress() {
        val later = now.plus(Duration.ofMinutes(1))
        val retried = dueStory().claimBy(claim, now).postpone(retry, now)
            .claimBy(AiTestFixture.summaryClaim(expiresAt = later.plusSeconds(1)), later)

        val extended = retried.extendClaim(later.plusSeconds(300))

        assertEquals(later.plusSeconds(1), retried.claim?.expiresAt)
        assertEquals(1, retried.retryAttempts)
        assertEquals(later.plusSeconds(300), extended.claim?.expiresAt)
        assertEquals(claim.token, extended.claim?.token)
        assertEquals(0, extended.retryAttempts)
        assertNull(extended.retryAfter)
        assertEquals(retried.version, extended.version)
    }

    @Test
    @DisplayName("요약이 남은 채로 내려놓으면 라운드와 초안을 두고 먼저 온 다른 story의 뒤로 간다")
    fun yieldBehindOthers() {
        val later = now.plusSeconds(30)
        val progressed = dueStory().claimBy(claim, now).openRound(stepSize = 2, now = now)
            .applyStep(AiTestFixture.summaryStep(throughSeq = 2, articleCount = 2), now)

        val yielded = progressed.yieldClaim(later)

        assertEquals(claim, progressed.claim)
        assertNull(yielded.claim)
        assertEquals(later, yielded.summaryDueAt)
        assertEquals(progressed.round, yielded.round)
    }

    @Test
    @DisplayName("라운드를 닫거나 격리하거나 흡수되면 맡은 표시와 재시도를 비운다")
    fun clearClaimAtEnd() {
        val claimed = dueStory().claimBy(claim, now)
        val ended = listOf(
            AiTestFixture.summarized(claimed),
            AiTestFixture.quarantined(claimed),
            claimed.mergeInto(AiTestFixture.OTHER_STORY_ID, now),
            claimed.openRound(stepSize = 3, now = now).restartRound(PendingArticles.NONE, now)
        )

        ended.forEach {
            assertNull(it.claim)
            assertNull(it.retryAfter)
            assertEquals(0, it.retryAttempts)
        }
    }

    @Test
    @DisplayName("분리 응답을 기다리게 된 묶음은 초안을 그대로 두고 지나가며 미요약 수에서 빠진다")
    fun skipAwaitingArticles() {
        val opened = dueStory().openRound(stepSize = 1, now = now)
            .applyStep(AiTestFixture.summaryStep(throughSeq = 1), now)
        val awaiting = AiTestFixture.storyArticle(seq = 2).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now)

        val waiting = opened.awaitSplit(listOf(awaiting), PendingArticles(count = 2, oldestAttachedAt = now), now)

        assertEquals(1, opened.round?.cursorSeq)
        assertEquals(3, opened.pendingCount)
        assertEquals(2, waiting.round?.cursorSeq)
        assertEquals(opened.round?.draft, waiting.round?.draft)
        assertEquals(1, waiting.round?.coveredCount)
        assertEquals(2, waiting.pendingCount)
        assertFailsWith<IllegalArgumentException> {
            opened.awaitSplit(listOf(AiTestFixture.storyArticle(seq = 2)), PendingArticles.NONE, now)
        }
    }
}
