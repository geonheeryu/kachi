package me.rgunny.kachi.story.application.port.inbound.assembly.model

import kotlin.test.assertFailsWith
import me.rgunny.kachi.story.domain.NewStoryLinkDecision
import me.rgunny.kachi.story.fixture.StoryTestFixture.NEWS_ID
import me.rgunny.kachi.story.fixture.StoryTestFixture.STORY_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 조립 결과의 재전달 여부와 기사 수 불변식 테스트.
 */
@DisplayName("AssembleStoryResult")
class AssembleStoryResultTest {

    @Test
    @DisplayName("재전달인데 기사 수가 있으면 거부한다")
    fun rejectReplayedWithArticleCount() {
        assertFailsWith<IllegalArgumentException> { result(replayed = true, storyArticleCount = 2) }
    }

    @Test
    @DisplayName("재전달이 아닌데 기사 수가 없으면 거부한다")
    fun rejectAttachedWithoutArticleCount() {
        assertFailsWith<IllegalArgumentException> { result(replayed = false, storyArticleCount = null) }
    }

    @Test
    @DisplayName("기사 수가 1보다 작으면 거부한다")
    fun rejectNonPositiveArticleCount() {
        assertFailsWith<IllegalArgumentException> { result(replayed = false, storyArticleCount = 0) }
    }

    private fun result(replayed: Boolean, storyArticleCount: Int?): AssembleStoryResult {
        return AssembleStoryResult(
            newsId = NEWS_ID,
            storyId = STORY_ID,
            decision = NewStoryLinkDecision(candidateStoryId = null, similarity = null),
            replayed = replayed,
            storyArticleCount = storyArticleCount
        )
    }
}
