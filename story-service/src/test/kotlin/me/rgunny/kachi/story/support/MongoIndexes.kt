package me.rgunny.kachi.story.support

import kotlin.reflect.KClass
import kotlinx.coroutines.reactor.awaitSingle
import org.bson.Document
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query
import reactor.core.publisher.Mono

/**
 * 조회의 실행 계획에서 index와 stage를 읽는 도구.
 */
class MongoIndexes(
    private val mongoTemplate: ReactiveMongoTemplate
) {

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
