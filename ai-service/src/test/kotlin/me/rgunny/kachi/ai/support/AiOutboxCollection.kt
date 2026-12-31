package me.rgunny.kachi.ai.support

import me.rgunny.kachi.ai.adapter.outbound.persistence.outbox.AiOutboxMongoDocument
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import org.springframework.data.mongodb.core.ReactiveMongoTemplate

/**
 * 통합 테스트가 ai_outbox collection을 어댑터를 거치지 않고 직접 다루는 헬퍼.
 */
class AiOutboxCollection(
    private val mongoTemplate: ReactiveMongoTemplate
) {

    fun clear() {
        mongoTemplate.remove(AiOutboxMongoDocument::class.java).all().block()
    }

    fun insert(outbox: AiOutbox) {
        mongoTemplate.insert(AiOutboxMongoDocument.fromDomain(outbox)).block()
    }

    fun findAll(): List<AiOutboxMongoDocument> {
        return mongoTemplate.findAll(AiOutboxMongoDocument::class.java).collectList().block().orEmpty()
    }
}
