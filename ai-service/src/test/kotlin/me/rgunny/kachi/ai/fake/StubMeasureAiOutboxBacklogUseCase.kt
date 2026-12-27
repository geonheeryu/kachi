package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.inbound.outbox.MeasureAiOutboxBacklogUseCase
import me.rgunny.kachi.ai.application.port.inbound.outbox.model.AiOutboxBacklog
import me.rgunny.kachi.ai.fixture.AiTestFixture

/**
 * 지정한 측정값을 돌려주는 fake.
 */
class StubMeasureAiOutboxBacklogUseCase : MeasureAiOutboxBacklogUseCase {

    var backlog: AiOutboxBacklog = AiTestFixture.outboxBacklog()
    var failure: Throwable? = null

    override suspend fun measure(): AiOutboxBacklog {
        failure?.let { throw it }

        return backlog
    }
}
