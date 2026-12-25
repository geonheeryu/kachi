package me.rgunny.kachi.ai.support

import kotlin.reflect.KClass
import kotlinx.coroutines.reactor.awaitSingle
import org.bson.Document
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.index.IndexResolver
import org.springframework.data.mongodb.core.query.Query
import reactor.core.publisher.Mono

/**
 * Document에 선언한 index를 만들고 조회가 고른 index를 읽는 도구.
 */
class MongoIndexes(
    private val mongoTemplate: ReactiveMongoTemplate
) {

    /**
     * [documentType]에 선언한 index를 만들고 끝날 때까지 기다리는 함수.
     *
     * reactive 자동 index 생성은 비동기라 끝난 시점을 알 수 없다.
     */
    fun createDeclared(documentType: KClass<*>) {
        IndexResolver.create(mongoTemplate.converter.mappingContext)
            .resolveIndexFor(documentType.java)
            .forEach { index -> mongoTemplate.indexOps(documentType.java).createIndex(index).block() }
    }

    /**
     * MongoDB가 [query]를 실행할 때 고른 index 이름을 돌려주는 함수.
     */
    suspend fun chosenFor(documentType: KClass<*>, query: Query): List<String> {
        val collection = mongoTemplate.getCollection(mongoTemplate.getCollectionName(documentType.java)).awaitSingle()
        val explained = Mono.from(
            collection.find(query.queryObject)
                .sort(query.sortObject)
                .limit(query.limit)
                .explain(Document::class.java)
        ).awaitSingle()

        return indexNames(explained.get("queryPlanner", Document::class.java)["winningPlan"])
    }

    private fun indexNames(plan: Any?): List<String> {
        return when (plan) {
            is Document -> listOfNotNull(plan["indexName"] as? String) + plan.values.flatMap { indexNames(it) }
            is List<*> -> plan.flatMap { indexNames(it) }
            else -> emptyList()
        }
    }
}
