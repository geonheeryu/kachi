package me.rgunny.kachi.collector.adapter.outbound.persistence.cursor

import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import me.rgunny.kachi.collector.application.port.outbound.cursor.ProviderKeywordCursorPersistencePort
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Component

/**
 * keyword cursor 저장소 출력 포트의 MongoDB 구현.
 */
@Component
class ProviderKeywordCursorPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate
) : ProviderKeywordCursorPersistencePort {

    override suspend fun find(source: NewsSource): CollectedKeyword? {
        return mongoTemplate.findById(source.name, ProviderKeywordCursorMongoDocument::class.java)
            .awaitSingleOrNull()
            ?.toCollectedKeyword()
    }

    override suspend fun save(source: NewsSource, keyword: CollectedKeyword) {
        val query = Query.query(Criteria.where(FIELD_ID).`is`(source.name))
        val update = Update().set(FIELD_KEYWORD, keyword.value)

        mongoTemplate.upsert(query, update, ProviderKeywordCursorMongoDocument::class.java)
            .awaitSingle()
    }

    private companion object {
        const val FIELD_ID = "_id"
        const val FIELD_KEYWORD = "keyword"
    }
}
