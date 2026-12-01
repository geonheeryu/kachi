package me.rgunny.kachi.story.adapter.inbound.messaging

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import me.rgunny.kachi.ai.contract.AiStorySplitRequestedEvent
import me.rgunny.kachi.story.adapter.inbound.messaging.exception.InvalidSplitRequestedMessageException
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import me.rgunny.kachi.story.fixture.StoryTestFixture.STORY_ID
import me.rgunny.kachi.story.fixture.StoryTestFixture.newsId
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** 계약 값의 변환과 거부를 보는 테스트. */
@DisplayName("SplitRequestedEventMapper")
class SplitRequestedEventMapperTest {

    @Test
    @DisplayName("계약의 값을 분리 요청 명령으로 옮긴다")
    fun mapEvent() {
        val command = SplitRequestedEventMapper.toCommand(event())

        assertEquals("request-1", command.requestId)
        assertEquals(STORY_ID, command.storyId)
        assertEquals(listOf(newsId(1)), command.newsIds)
    }

    @Test
    @DisplayName("지원하지 않는 schemaVersion은 전용 예외로 거부한다")
    fun rejectUnsupportedSchemaVersion() {
        assertFailsWith<InvalidSplitRequestedMessageException> {
            SplitRequestedEventMapper.toCommand(event(schemaVersion = AiStorySplitRequestedEvent.CURRENT_SCHEMA_VERSION - 1))
        }
    }

    @Test
    @DisplayName("명령 검증의 IllegalArgumentException은 전용 예외의 원인으로 남는다")
    fun wrapCommandValidationFailure() {
        val blankRequestId = assertFailsWith<InvalidSplitRequestedMessageException> { SplitRequestedEventMapper.toCommand(event(requestId = "")) }
        val emptyNewsIds = assertFailsWith<InvalidSplitRequestedMessageException> { SplitRequestedEventMapper.toCommand(event(newsIds = emptyList())) }
        val malformedStoryId = assertFailsWith<InvalidSplitRequestedMessageException> { SplitRequestedEventMapper.toCommand(event(storyId = "x")) }

        assertIs<IllegalArgumentException>(blankRequestId.cause)
        assertIs<IllegalArgumentException>(emptyNewsIds.cause)
        assertIs<IllegalArgumentException>(malformedStoryId.cause)
    }

    @Test
    @DisplayName("newsIds의 null 원소는 전용 예외로 거부한다")
    fun rejectNullNewsId() {
        @Suppress("UNCHECKED_CAST")
        val newsIds = listOf<String?>(newsId(1).value.toString(), null) as List<String>

        val error = assertFailsWith<InvalidSplitRequestedMessageException> { SplitRequestedEventMapper.toCommand(event(newsIds = newsIds)) }

        assertIs<NullPointerException>(error.cause)
    }

    private fun event(
        schemaVersion: Int = AiStorySplitRequestedEvent.CURRENT_SCHEMA_VERSION,
        requestId: String = "request-1",
        storyId: String = STORY_ID.value.toString(),
        newsIds: List<String> = listOf(newsId(1).value.toString())
    ): AiStorySplitRequestedEvent {
        return AiStorySplitRequestedEvent(
            schemaVersion = schemaVersion,
            requestId = requestId,
            storyId = storyId,
            newsIds = newsIds,
            requestedAt = NOW
        )
    }
}
