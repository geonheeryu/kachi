package me.rgunny.kachi.collector.support

import kotlin.reflect.KClass
import kotlinx.coroutines.reactor.awaitSingle
import org.bson.Document
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.index.IndexResolver
import org.springframework.data.mongodb.core.mapping.Document as MongoDocument
import org.springframework.data.mongodb.core.query.Query
import reactor.core.publisher.Mono

/**
 * Document에 선언한 index를 만들고 조회의 실행 계획을 읽는 도구.
 */
class MongoIndexes(
    private val mongoTemplate: ReactiveMongoTemplate
) {

    /**
     * 모듈의 모든 document에 선언한 index를 만들고 끝날 때까지 기다리는 함수.
     *
     * reactive 자동 index 생성은 비동기라 끝난 시점을 알 수 없다.
     */
    fun createDeclared() {
        val mappingContext = mongoTemplate.converter.mappingContext
        val resolver = IndexResolver.create(mappingContext)

        mappingContext.persistentEntities
            .filter { it.isAnnotationPresent(MongoDocument::class.java) }
            .map { it.type }
            .forEach { type ->
                resolver.resolveIndexFor(type)
                    .forEach { index -> mongoTemplate.indexOps(type).createIndex(index).block() }
            }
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

    private suspend fun winningPlan(documentType: KClass<*>, query: Query): Any? {
        val collection = mongoTemplate.getCollection(mongoTemplate.getCollectionName(documentType.java)).awaitSingle()
        val explained = Mono.from(
            collection.find(query.queryObject)
                .sort(query.sortObject)
                .limit(query.limit)
                .explain(Document::class.java)
        ).awaitSingle()

        return explained.get("queryPlanner", Document::class.java)["winningPlan"]
    }

    private fun valuesOf(key: String, plan: Any?): List<String> {
        return when (plan) {
            is Document -> listOfNotNull(plan[key] as? String) + plan.values.flatMap { valuesOf(key, it) }
            is List<*> -> plan.flatMap { valuesOf(key, it) }
            else -> emptyList()
        }
    }
}
