package me.rgunny.kachi.ai.domain.story

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AiStoryArticle")
class AiStoryArticleTest {

    @Test
    @DisplayName("생성 직후에는 미요약이고 제목·발췌문은 다듬어 담는다")
    fun createPendingArticle() {
        val article = AiStoryArticle.create(
            newsId = AiTestFixture.NEWS_ID,
            storyId = AiTestFixture.STORY_ID,
            source = "GOOGLE",
            title = " NVIDIA news ",
            excerpt = " excerpt ",
            url = "https://news.example.com/1",
            publishedAt = AiTestFixture.NOW,
            collectedAt = AiTestFixture.NOW,
            attachedAt = AiTestFixture.NOW
        )

        assertTrue(article.pending)
        assertNull(article.summarizedInVersion)
        assertEquals("NVIDIA news", article.title)
        assertEquals("excerpt", article.excerpt)
    }

    @Test
    @DisplayName("빈 제목이나 발췌문은 거부한다")
    fun rejectBlankFields() {
        assertFailsWith<IllegalArgumentException> { AiTestFixture.storyArticle(title = " ") }
    }

    @Test
    @DisplayName("요약 버전에 실리면 수집 시각은 그대로이고 두 번 실릴 수 없다")
    fun summarizedInVersionOnce() {
        val article = AiTestFixture.storyArticle()

        val summarized = article.summarizedIn(1)

        assertEquals(1L, summarized.summarizedInVersion)
        assertEquals(article.collectedAt, summarized.collectedAt)
        assertFailsWith<IllegalArgumentException> { summarized.summarizedIn(2) }
    }

    @Test
    @DisplayName("같은 제목이 이미 있는 기사는 미요약이 아니고 버전에 실리거나 소속을 옮기지 않는다")
    fun markRepeatedPendingArticle() {
        val article = AiTestFixture.storyArticle()

        val repeated = article.markRepeated()

        assertTrue(repeated.repeated)
        assertFalse(article.repeated)
        assertFalse(repeated.pending)
        assertNull(repeated.summarizedInVersion)
        assertFailsWith<IllegalArgumentException> { repeated.summarizedIn(1) }
        assertFailsWith<IllegalArgumentException> { repeated.reassign(AiTestFixture.OTHER_STORY_ID) }
        assertFailsWith<IllegalArgumentException> { AiTestFixture.storyArticle().summarizedIn(1).markRepeated() }
    }

    @Test
    @DisplayName("미요약 기사만 수집 시각을 그대로 갖고 소속을 옮긴다")
    fun reassignOnlyPending() {
        val article = AiTestFixture.storyArticle()

        val reassigned = article.reassign(AiTestFixture.OTHER_STORY_ID)

        assertEquals(AiTestFixture.OTHER_STORY_ID, reassigned.storyId)
        assertEquals(article.collectedAt, reassigned.collectedAt)
        assertTrue(reassigned.pending)
        assertFailsWith<IllegalArgumentException> {
            AiTestFixture.storyArticle().summarizedIn(1).reassign(AiTestFixture.OTHER_STORY_ID)
        }
    }
}
