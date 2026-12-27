package me.rgunny.kachi.story.fake

import me.rgunny.kachi.story.application.port.inbound.outbox.MeasureStoryOutboxBacklogUseCase
import me.rgunny.kachi.story.application.port.inbound.outbox.model.StoryOutboxBacklog
import me.rgunny.kachi.story.fixture.StoryTestFixture

/**
 * 지정한 측정값을 돌려주는 fake.
 */
class StubMeasureStoryOutboxBacklogUseCase : MeasureStoryOutboxBacklogUseCase {

    var backlog: StoryOutboxBacklog = StoryTestFixture.outboxBacklog()
    var failure: Throwable? = null

    override suspend fun measure(): StoryOutboxBacklog {
        failure?.let { throw it }

        return backlog
    }
}
