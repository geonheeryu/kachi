package me.rgunny.kachi.ai.domain.story

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AiStoryArticle")
class AiStoryArticleTest {

    private val now = AiTestFixture.NOW

    @Test
    @DisplayName("생성 직후에는 요약에 싣는 기사이고 제목·발췌문은 다듬어 담는다")
    fun createActiveArticle() {
        val article = AiStoryArticle.create(
            newsId = AiTestFixture.NEWS_ID,
            storyId = AiTestFixture.STORY_ID,
            seq = 7,
            source = "GOOGLE",
            title = " NVIDIA news ",
            excerpt = " excerpt ",
            url = "https://news.example.com/1",
            publishedAt = AiTestFixture.NOW,
            collectedAt = AiTestFixture.NOW,
            attachedAt = AiTestFixture.NOW
        )

        assertEquals(7, article.seq)
        assertEquals(AiStoryArticleStatus.ACTIVE, article.status)
        assertEquals("NVIDIA news", article.title)
        assertEquals("excerpt", article.excerpt)
    }

    @Test
    @DisplayName("빈 제목이나 1보다 작은 일련번호는 거부한다")
    fun rejectInvalidFields() {
        assertFailsWith<IllegalArgumentException> { AiTestFixture.storyArticle(title = " ") }
        assertFailsWith<IllegalArgumentException> { AiTestFixture.storyArticle(seq = 0) }
    }

    @Test
    @DisplayName("같은 제목이 이미 있는 기사는 일련번호를 지킨 채 한 번만 요약에서 빠진다")
    fun markRepeatedOnce() {
        val article = AiTestFixture.storyArticle(seq = 3)

        val repeated = article.markRepeated()

        assertEquals(AiStoryArticleStatus.REPEATED, repeated.status)
        assertEquals(3, repeated.seq)
        assertEquals(AiStoryArticleStatus.ACTIVE, article.status)
        assertFailsWith<IllegalStateException> { repeated.markRepeated() }
    }

    @Test
    @DisplayName("제외한 기사는 사유와 시도를 갖고 다시 뺄 수 없다")
    fun excludeOnce() {
        val exclusion = AiTestFixture.articleExclusion()

        val article = AiTestFixture.storyArticle(seq = 3)

        val excluded = article.exclude(exclusion)

        assertEquals(AiStoryArticleStatus.ACTIVE, article.status)
        assertEquals(AiStoryArticleStatus.EXCLUDED, excluded.status)
        assertEquals(exclusion, excluded.exclusion)
        assertEquals(3, excluded.seq)
        assertFailsWith<IllegalStateException> { excluded.exclude(exclusion) }
        assertFailsWith<IllegalStateException> { excluded.markRepeated() }
    }

    @Test
    @DisplayName("분리를 요청한 기사는 요청과 시각을 갖고 다시 요청할 수 없다")
    fun awaitSplitOnce() {
        val article = AiTestFixture.storyArticle(seq = 3)

        val waiting = article.awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now)

        assertEquals(AiStoryArticleStatus.ACTIVE, article.status)
        assertTrue(waiting.awaitingSplit)
        assertEquals(AiTestFixture.SPLIT_REQUEST_ID, waiting.split.requestId)
        assertEquals(now, waiting.split.requestedAt)
        assertEquals(3, waiting.seq)
        assertFailsWith<IllegalStateException> { waiting.awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now) }
    }

    @Test
    @DisplayName("응답을 기다리던 기사는 분리되면 새 story의 요약할 기사가 된다")
    fun moveWaitingBySplit() {
        val waiting = AiTestFixture.storyArticle(seq = 3).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now)

        val moved = waiting.moveBySplit(AiTestFixture.OTHER_STORY_ID, seq = 1, splitAt = now.plusSeconds(60))

        assertEquals(AiTestFixture.STORY_ID, waiting.storyId)
        assertEquals(AiTestFixture.OTHER_STORY_ID, moved.storyId)
        assertEquals(1, moved.seq)
        assertEquals(AiStoryArticleStatus.ACTIVE, moved.status)
        assertEquals(ArticleSplit.moved(now.plusSeconds(60)), moved.split)
    }

    @Test
    @DisplayName("제외한 기사는 분리로 옮겨도 제외한 채다")
    fun keepExclusionWhenMovedBySplit() {
        val excluded = AiTestFixture.storyArticle(seq = 3).exclude(AiTestFixture.articleExclusion())

        val moved = excluded.moveBySplit(AiTestFixture.OTHER_STORY_ID, seq = 1, splitAt = now)

        assertEquals(AiStoryArticleStatus.EXCLUDED, moved.status)
        assertEquals(excluded.exclusion, moved.exclusion)
    }

    @Test
    @DisplayName("분리가 거절된 기사는 새 일련번호로 돌아오고 다시 분리를 요청할 수 없다")
    fun returnFromRejectedSplit() {
        val waiting = AiTestFixture.storyArticle(seq = 3).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now)

        val returned = waiting.returnFromSplit(seq = 7, reason = SplitRejectionReason.TOO_SIMILAR)

        assertTrue(waiting.awaitingSplit)
        assertEquals(AiStoryArticleStatus.ACTIVE, returned.status)
        assertEquals(7, returned.seq)
        assertTrue(returned.split.rejected)
        assertFailsWith<IllegalStateException> { returned.returnFromSplit(seq = 8, reason = SplitRejectionReason.TOO_SIMILAR) }
        assertFailsWith<IllegalStateException> { returned.awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now) }
    }

    @Test
    @DisplayName("병합으로 옮긴 기사는 story와 일련번호만 바뀐다")
    fun moveByMerge() {
        val waiting = AiTestFixture.storyArticle(seq = 3).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now)

        val moved = waiting.moveByMerge(AiTestFixture.OTHER_STORY_ID, seq = 9)

        assertEquals(AiTestFixture.STORY_ID, waiting.storyId)
        assertEquals(3, waiting.seq)
        assertEquals(AiTestFixture.OTHER_STORY_ID, moved.storyId)
        assertEquals(9, moved.seq)
        assertEquals(waiting.split, moved.split)
        assertTrue(moved.awaitingSplit)
    }

    @Test
    @DisplayName("제외한 기사만 새 자리의 요약할 기사로 되돌리고 제외 기록을 지운다")
    fun restoreExcluded() {
        val excluded = AiTestFixture.storyArticle(seq = 3).exclude(AiTestFixture.articleExclusion())

        val restored = excluded.restoreTo(AiTestFixture.OTHER_STORY_ID, 9)

        assertEquals(AiStoryArticleStatus.EXCLUDED, excluded.status)
        assertEquals(3, excluded.seq)
        assertEquals(AiStoryArticleStatus.ACTIVE, restored.status)
        assertEquals(AiTestFixture.OTHER_STORY_ID, restored.storyId)
        assertEquals(9, restored.seq)
        assertNull(restored.exclusion)
        assertFailsWith<IllegalStateException> { restored.restoreTo(AiTestFixture.STORY_ID, 10) }
    }

    @Test
    @DisplayName("제외를 두 번 확인해도 처음 확인한 시각이 남는다")
    fun acknowledgeOnce() {
        val excluded = AiTestFixture.storyArticle().exclude(AiTestFixture.articleExclusion())

        val acknowledged = excluded.acknowledgeExclusion(now).acknowledgeExclusion(now.plusSeconds(60))

        assertNull(excluded.exclusion?.acknowledgedAt)
        assertEquals(now, acknowledged.exclusion?.acknowledgedAt)
        assertFailsWith<IllegalStateException> { AiTestFixture.storyArticle().acknowledgeExclusion(now) }
    }
}
