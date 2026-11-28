package me.rgunny.kachi.story.application.port.outbound.outbox.model

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.story.domain.StoryArticle
import me.rgunny.kachi.story.domain.StoryId
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import me.rgunny.kachi.story.fixture.StoryTestFixture.article
import me.rgunny.kachi.story.fixture.StoryTestFixture.newsId
import me.rgunny.kachi.story.fixture.StoryTestFixture.story
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StorySplitEvent")
class StorySplitEventTest {
    private val newStoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-000000000002"))
    private val kept = article(newsId = newsId(1), keywords = listOf("nvidia", "gpu"))
    private val movedFirst = article(newsId = newsId(2), keywords = listOf("tsmc"))
    private val movedSecond = article(newsId = newsId(3), keywords = listOf("ai"))

    /** 기사 셋 가운데 하나만 남긴 원 story. */
    private val original = story(kept).attach(movedFirst, NOW).attach(movedSecond, NOW).recompose(listOf(kept), NOW)

    /** 옮긴 기사 둘로 이룬 새 story. */
    private val newStory = story(movedFirst.copyTo(newStoryId)).attach(movedSecond.copyTo(newStoryId), NOW)
    private val movedNewsIds = listOf(movedFirst.newsId, movedSecond.newsId)

    @Test
    @DisplayName("원 story가 파티션 키이고 원 story와 새 story가 이벤트 키를 이룬다")
    fun keysFromBothStories() {
        val event = StorySplitEvent.from(original, newStory, movedNewsIds, NOW)

        assertEquals(StoryOutboxEventType.SPLIT, event.type)
        assertEquals(1, event.schemaVersion)
        assertEquals("split:${original.id.value}:${newStoryId.value}", event.eventKey)
        assertEquals(original.id.value.toString(), event.partitionKey)
    }

    @Test
    @DisplayName("옮긴 기사와 분리 뒤 두 story의 version·키워드·기사 수를 싣는다")
    fun snapshotOfBothStoriesAfterSplit() {
        val event = StorySplitEvent.from(original, newStory, movedNewsIds, NOW)

        assertEquals(original.id.value, event.storyId)
        assertEquals(newStoryId.value, event.newStoryId)
        assertEquals(listOf(movedFirst.newsId.value, movedSecond.newsId.value), event.newsIds)
        assertEquals(3L, event.storyVersion)
        assertEquals(listOf("gpu", "nvidia"), event.storyKeywords)
        assertEquals(1, event.storyArticleCount)
        assertEquals(1L, event.newStoryVersion)
        assertEquals(listOf("ai", "tsmc"), event.newStoryKeywords)
        assertEquals(2, event.newStoryArticleCount)
        assertEquals(NOW, event.splitAt)
    }

    @Test
    @DisplayName("원 story와 새 story가 같으면 만들 수 없다")
    fun rejectSameStory() {
        assertFailsWith<IllegalArgumentException> { StorySplitEvent.from(original, original, movedNewsIds, NOW) }
    }

    @Test
    @DisplayName("옮긴 기사가 없으면 만들 수 없다")
    fun rejectNoMovedArticles() {
        assertFailsWith<IllegalArgumentException> { StorySplitEvent.from(original, newStory, emptyList(), NOW) }
    }

    private fun StoryArticle.copyTo(storyId: StoryId): StoryArticle {
        return article(newsId = newsId, keywords = matchedKeywords.map { it.value }, storyId = storyId)
    }
}
