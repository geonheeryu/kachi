package me.rgunny.kachi.story.fake

import me.rgunny.kachi.story.application.port.inbound.assembly.AssembleStoryUseCase
import me.rgunny.kachi.story.application.port.inbound.assembly.model.AssembleStoryResult
import me.rgunny.kachi.story.application.port.inbound.assembly.model.AttachArticleCommand
import me.rgunny.kachi.story.domain.LinkDecision
import me.rgunny.kachi.story.domain.NewStoryLinkDecision
import me.rgunny.kachi.story.fixture.StoryTestFixture

/**
 * 받은 명령을 기록하고 정해 둔 결과나 실패를 돌려주는 조립 유스케이스.
 *
 * 돌려주는 결과의 판정, 재전달 여부, 기사 수는 [decision], [replayed], [storyArticleCount]다.
 */
class FakeAssembleStoryUseCase : AssembleStoryUseCase {

    val commands: MutableList<AttachArticleCommand> = mutableListOf()
    var failure: Throwable? = null
    var decision: LinkDecision = NewStoryLinkDecision(candidateStoryId = null, similarity = null)
    var replayed: Boolean = false
    var storyArticleCount: Int? = 1

    override suspend fun assemble(command: AttachArticleCommand): AssembleStoryResult {
        commands += command
        failure?.let { throw it }

        return AssembleStoryResult(
            newsId = command.newsId,
            storyId = StoryTestFixture.STORY_ID,
            decision = decision,
            replayed = replayed,
            storyArticleCount = storyArticleCount
        )
    }
}
