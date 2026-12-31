package me.rgunny.kachi.ai.domain.story

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AiStoryArticle")
class AiStoryArticleTest {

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
}
