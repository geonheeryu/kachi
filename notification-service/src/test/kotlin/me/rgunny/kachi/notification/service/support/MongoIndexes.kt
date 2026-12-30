package me.rgunny.kachi.notification.service.support

import kotlin.reflect.KClass
import kotlinx.coroutines.reactor.awaitSingle
import org.bson.Document
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.index.IndexResolver
import org.springframework.data.mongodb.core.query.Query
import reactor.core.publisher.Mono

/**
 * Document에 선언한 index를 만들고 조회의 실행 계획을 읽는 도구.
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
        return valuesOf("indexName", winningPlan(documentType, query))
    }

    /**
     * MongoDB가 [query]를 실행할 때 거치는 stage 이름을 돌려주는 함수.
     */
    suspend fun stagesFor(documentType: KClass<*>, query: Query): List<String> {
        return valuesOf("stage", winningPlan(documentType, query))
    }

    /**
     * MongoDB가 [query]를 실행하려고 견준 계획의 수를 돌려주는 함수.
     */
    suspend fun planCountFor(documentType: KClass<*>, query: Query): Int {
        return queryPlanner(documentType, query).getList("rejectedPlans", Document::class.java).size + 1
    }

    private suspend fun winningPlan(documentType: KClass<*>, query: Query): Any? {
        return queryPlanner(documentType, query)["winningPlan"]
    }

    private suspend fun queryPlanner(documentType: KClass<*>, query: Query): Document {
        val collection = mongoTemplate.getCollection(mongoTemplate.getCollectionName(documentType.java)).awaitSingle()
        val explained = Mono.from(
            collection.find(query.queryObject)
                .sort(query.sortObject)
                .limit(query.limit)
                .hintString(query.hint)
                .explain(Document::class.java)
        ).awaitSingle()

        return explained.get("queryPlanner", Document::class.java)
    }

    private fun valuesOf(key: String, plan: Any?): List<String> {
        return when (plan) {
            is Document -> listOfNotNull(plan[key] as? String) + plan.values.flatMap { valuesOf(key, it) }
            is List<*> -> plan.flatMap { valuesOf(key, it) }
            else -> emptyList()
        }
    }
}
