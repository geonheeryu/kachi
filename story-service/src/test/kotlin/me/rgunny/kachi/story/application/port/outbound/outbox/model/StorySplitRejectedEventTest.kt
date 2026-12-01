package me.rgunny.kachi.story.application.port.outbound.outbox.model

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.story.domain.SplitRejectionReason
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType
import me.rgunny.kachi.story.fixture.StoryTestFixture.NEWS_ID
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import me.rgunny.kachi.story.fixture.StoryTestFixture.STORY_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@DisplayName("StorySplitRejectedEvent")
class StorySplitRejectedEventTest {

    @Test
    @DisplayName("요청과 거절 사유·시각을 그대로 싣는다")
    fun carryRequestAndReason() {
        val event = event(reason = SplitRejectionReason.TOO_SIMILAR)

        assertEquals(StoryOutboxEventType.SPLIT_REJECTED, event.type)
        assertEquals(1, event.schemaVersion)
        assertEquals(REQUEST_ID, event.requestId)
        assertEquals(STORY_ID.value, event.storyId)
        assertEquals(listOf(NEWS_ID.value), event.newsIds)
        assertEquals(SplitRejectionReason.TOO_SIMILAR, event.reason)
        assertEquals(NOW, event.rejectedAt)
    }

    @ParameterizedTest
    @EnumSource(SplitRejectionReason::class)
    @DisplayName("요청 식별자와 사유가 이벤트 키를 이루고 storyId가 파티션 키다")
    fun keysFromRequestAndReason(reason: SplitRejectionReason) {
        val event = event(reason = reason)

        assertEquals("split-rejected:$REQUEST_ID:${reason.name}", event.eventKey)
        assertEquals(STORY_ID.value.toString(), event.partitionKey)
    }

    @Test
    @DisplayName("요청 식별자가 비어 있으면 만들 수 없다")
    fun rejectBlankRequestId() {
        assertFailsWith<IllegalArgumentException> { event(requestId = " ") }
    }

    private fun event(
        requestId: String = REQUEST_ID,
        reason: SplitRejectionReason = SplitRejectionReason.NOT_IN_STORY
    ): StorySplitRejectedEvent {
        return StorySplitRejectedEvent(
            requestId = requestId,
            storyId = STORY_ID.value,
            newsIds = listOf(NEWS_ID.value),
            reason = reason,
            rejectedAt = NOW
        )
    }

    private companion object {
        const val REQUEST_ID = "split:018f0000-0000-7000-8000-000000000001:2"
    }
}
