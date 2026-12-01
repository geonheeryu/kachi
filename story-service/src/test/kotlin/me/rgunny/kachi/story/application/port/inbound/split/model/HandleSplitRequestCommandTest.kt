package me.rgunny.kachi.story.application.port.inbound.split.model

import kotlin.test.assertFailsWith
import me.rgunny.kachi.story.fixture.StoryTestFixture.NEWS_ID
import me.rgunny.kachi.story.fixture.StoryTestFixture.STORY_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("HandleSplitRequestCommand")
class HandleSplitRequestCommandTest {

    @Test
    @DisplayName("빈 requestId는 거부한다")
    fun rejectBlankRequestId() {
        assertFailsWith<IllegalArgumentException> {
            HandleSplitRequestCommand(requestId = " ", storyId = STORY_ID, newsIds = listOf(NEWS_ID))
        }
    }

    @Test
    @DisplayName("기사가 없는 요청은 거부한다")
    fun rejectEmptyNewsIds() {
        assertFailsWith<IllegalArgumentException> {
            HandleSplitRequestCommand(requestId = "request-1", storyId = STORY_ID, newsIds = emptyList())
        }
    }
}
