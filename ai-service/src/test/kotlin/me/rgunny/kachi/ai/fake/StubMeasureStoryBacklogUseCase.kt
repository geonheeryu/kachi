package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.inbound.backlog.MeasureStoryBacklogUseCase
import me.rgunny.kachi.ai.application.port.inbound.backlog.model.StoryBacklog
import me.rgunny.kachi.ai.fixture.AiTestFixture

/**
 * 지정한 측정값을 돌려주는 fake.
 *
 * [failure]가 있으면 던진다.
 */
class StubMeasureStoryBacklogUseCase : MeasureStoryBacklogUseCase {

    var backlog: StoryBacklog = AiTestFixture.storyBacklog()
    var failure: Throwable? = null

    override suspend fun measure(): StoryBacklog {
        failure?.let { throw it }

        return backlog
    }
}
