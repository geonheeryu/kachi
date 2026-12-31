package me.rgunny.kachi.ai.adapter.inbound.messaging

import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.story.contract.StoryArticleAttachedEvent
import me.rgunny.kachi.story.contract.StoryArticleSource
import me.rgunny.kachi.story.contract.StoryMergedEvent
import me.rgunny.kachi.story.contract.StorySplitEvent
import me.rgunny.kachi.story.contract.StorySplitRejectedEvent
import me.rgunny.kachi.story.contract.StorySplitRejectionReason
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@DisplayName("StoryEventMapper")
class StoryEventMapperTest {

    private fun attachedEvent(
        schemaVersion: Int = StoryArticleAttachedEvent.CURRENT_SCHEMA_VERSION,
        newsId: String = AiTestFixture.NEWS_ID.toString()
    ): StoryArticleAttachedEvent {
        return StoryArticleAttachedEvent(
            schemaVersion = schemaVersion,
            storyId = AiTestFixture.STORY_ID.value.toString(),
            newsId = newsId,
            title = "기사 제목",
            excerpt = "발췌문",
            url = "https://news.example.com/1",
            source = StoryArticleSource.NAVER,
            publishedAt = Instant.parse("2026-06-02T23:00:00Z"),
            collectedAt = AiTestFixture.NOW.minusSeconds(60),
            storyVersion = 1,
            storyKeywords = listOf("NVIDIA", "GPU"),
            storyArticleCount = 2,
            attachedAt = AiTestFixture.NOW
        )
    }

    private fun splitEvent(): StorySplitEvent {
        return StorySplitEvent(
            storyId = AiTestFixture.STORY_ID.value.toString(),
            newStoryId = AiTestFixture.OTHER_STORY_ID.value.toString(),
            newsIds = listOf(AiTestFixture.NEWS_ID.toString()),
            storyVersion = 4,
            storyKeywords = listOf("NVIDIA"),
            storyArticleCount = 3,
            newStoryVersion = 0,
            newStoryKeywords = listOf("GPU"),
            newStoryArticleCount = 1,
            splitAt = AiTestFixture.NOW
        )
    }

    private fun splitRejectedEvent(): StorySplitRejectedEvent {
        return StorySplitRejectedEvent(
            requestId = AiTestFixture.SPLIT_REQUEST_ID,
            storyId = AiTestFixture.STORY_ID.value.toString(),
            newsIds = listOf(AiTestFixture.NEWS_ID.toString()),
            reason = StorySplitRejectionReason.TOO_SIMILAR,
            rejectedAt = AiTestFixture.NOW
        )
    }

    @Test
    @DisplayName("기사 이벤트를 기록 명령으로 옮긴다")
    fun mapAttachedEvent() {
        val command = StoryEventMapper.toRecordCommand(attachedEvent())

        assertEquals(AiTestFixture.STORY_ID, command.storyId)
        assertEquals(AiTestFixture.NEWS_ID, command.newsId)
        assertEquals("NAVER", command.source)
        assertEquals(AiTestFixture.storySnapshot(1, listOf("NVIDIA", "GPU"), 2), command.snapshot)
        assertEquals(AiTestFixture.NOW.minusSeconds(60), command.collectedAt)
        assertEquals(AiTestFixture.NOW, command.attachedAt)
    }

    @ParameterizedTest
    @EnumSource(StoryArticleSource::class)
    @DisplayName("계약 source enum은 값마다 이름으로 짝지어진다")
    fun mapEverySource(source: StoryArticleSource) {
        val command = StoryEventMapper.toRecordCommand(attachedEvent().copy(source = source))

        assertEquals(source.name, command.source)
    }

    @Test
    @DisplayName("병합 이벤트를 반영 명령으로 옮긴다")
    fun mapMergedEvent() {
        val command = StoryEventMapper.toMergeCommand(
            StoryMergedEvent(
                storyId = AiTestFixture.STORY_ID.value.toString(),
                mergedStoryId = AiTestFixture.OTHER_STORY_ID.value.toString(),
                storyVersion = 2,
                storyKeywords = listOf("NVIDIA", "GPU"),
                storyArticleCount = 3,
                mergedAt = AiTestFixture.NOW
            )
        )

        assertEquals(AiTestFixture.STORY_ID, command.storyId)
        assertEquals(AiTestFixture.OTHER_STORY_ID, command.mergedStoryId)
        assertEquals(AiTestFixture.storySnapshot(2, listOf("NVIDIA", "GPU"), 3), command.snapshot)
        assertEquals(AiTestFixture.NOW, command.mergedAt)
    }

    @Test
    @DisplayName("분리 이벤트를 두 story의 스냅샷이 든 명령으로 옮긴다")
    fun mapSplitEvent() {
        val command = StoryEventMapper.toSplitCommand(splitEvent())

        assertEquals(AiTestFixture.STORY_ID, command.storyId)
        assertEquals(AiTestFixture.OTHER_STORY_ID, command.newStoryId)
        assertEquals(listOf(AiTestFixture.NEWS_ID), command.newsIds)
        assertEquals(AiTestFixture.storySnapshot(4, listOf("NVIDIA"), 3), command.snapshot)
        assertEquals(AiTestFixture.storySnapshot(0, listOf("GPU"), 1), command.newSnapshot)
        assertEquals(AiTestFixture.NOW, command.splitAt)
    }

    @ParameterizedTest
    @EnumSource(StorySplitRejectionReason::class)
    @DisplayName("계약의 거절 사유는 값마다 이름으로 짝지어진다")
    fun mapEveryRejectionReason(reason: StorySplitRejectionReason) {
        val command = StoryEventMapper.toRejectCommand(splitRejectedEvent().copy(reason = reason))

        assertEquals(reason.name, command.reason.name)
        assertEquals(AiTestFixture.STORY_ID, command.storyId)
        assertEquals(AiTestFixture.SPLIT_REQUEST_ID, command.requestId)
        assertEquals(listOf(AiTestFixture.NEWS_ID), command.newsIds)
    }

    @Test
    @DisplayName("모르는 schemaVersion은 거부한다")
    fun rejectUnknownSchemaVersion() {
        assertFailsWith<IllegalArgumentException> {
            StoryEventMapper.toRecordCommand(attachedEvent(schemaVersion = StoryArticleAttachedEvent.CURRENT_SCHEMA_VERSION + 1))
        }
        assertFailsWith<IllegalArgumentException> {
            StoryEventMapper.toMergeCommand(
                StoryMergedEvent(
                    schemaVersion = StoryMergedEvent.CURRENT_SCHEMA_VERSION + 1,
                    storyId = AiTestFixture.STORY_ID.value.toString(),
                    mergedStoryId = AiTestFixture.OTHER_STORY_ID.value.toString(),
                    storyVersion = 2,
                    storyKeywords = listOf("NVIDIA", "GPU"),
                    storyArticleCount = 3,
                    mergedAt = AiTestFixture.NOW
                )
            )
        }
    }

    @Test
    @DisplayName("분리와 거절도 모르는 schemaVersion은 거부한다")
    fun rejectUnknownSplitSchemaVersion() {
        assertFailsWith<IllegalArgumentException> { StoryEventMapper.toSplitCommand(splitEvent().copy(schemaVersion = 9)) }
        assertFailsWith<IllegalArgumentException> {
            StoryEventMapper.toRejectCommand(splitRejectedEvent().copy(schemaVersion = 9))
        }
    }

    @Test
    @DisplayName("UUID가 아닌 id는 거부한다")
    fun rejectInvalidUuid() {
        assertFailsWith<IllegalArgumentException> {
            StoryEventMapper.toRecordCommand(attachedEvent(newsId = "not-a-uuid"))
        }
    }
}
