package me.rgunny.kachi.collector.support

import me.rgunny.kachi.collector.adapter.outbound.persistence.outbox.CollectorOutboxMongoDocument
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import org.springframework.data.mongodb.core.ReactiveMongoTemplate

/**
 * 통합 테스트가 collector_outbox collection을 어댑터를 거치지 않고 직접 다루는 헬퍼.
 */
class CollectorOutboxCollection(
    private val mongoTemplate: ReactiveMongoTemplate
) {

    fun clear() {
        mongoTemplate.remove(CollectorOutboxMongoDocument::class.java).all().block()
    }

    fun insert(outbox: CollectorOutbox) {
        mongoTemplate.insert(CollectorOutboxMongoDocument.fromDomain(outbox)).block()
    }

    fun findAll(): List<CollectorOutboxMongoDocument> {
        return mongoTemplate.findAll(CollectorOutboxMongoDocument::class.java).collectList().block().orEmpty()
    }
}
