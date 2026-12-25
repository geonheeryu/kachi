package me.rgunny.kachi.collector.fake

import me.rgunny.kachi.collector.application.port.inbound.outbox.MeasureCollectorOutboxBacklogUseCase
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.CollectorOutboxBacklog
import me.rgunny.kachi.collector.fixture.CollectorTestFixture

/**
 * 지정한 측정값을 돌려주는 fake.
 *
 * [failure]가 있으면 던진다.
 */
class StubMeasureCollectorOutboxBacklogUseCase : MeasureCollectorOutboxBacklogUseCase {

    var backlog: CollectorOutboxBacklog = CollectorTestFixture.outboxBacklog()
    var failure: Throwable? = null

    override suspend fun measure(): CollectorOutboxBacklog {
        failure?.let { throw it }

        return backlog
    }
}
