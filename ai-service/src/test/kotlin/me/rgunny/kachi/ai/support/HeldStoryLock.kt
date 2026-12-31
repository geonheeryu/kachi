package me.rgunny.kachi.ai.support

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.ai.adapter.outbound.persistence.story.AiStoryMongoDocument
import me.rgunny.kachi.ai.domain.story.AiStory
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait

/**
 * 커밋하지 않은 트랜잭션이 story document를 바꾸고 있는 상태에서 다른 저장을 부르는 헬퍼.
 */
class HeldStoryLock(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val transactionalOperator: TransactionalOperator
) {

    /**
     * [story]를 바꾸는 트랜잭션을 연 채 [action]을 그 트랜잭션 밖에서 부르고, 끝나면 되돌리는 함수.
     */
    suspend fun <T> during(story: AiStory, action: suspend () -> T): T {
        return transactionalOperator.executeAndAwait { transaction ->
            transaction.setRollbackOnly()
            // 내용이 같은 교체는 쓰기로 치지 않아 경합도 없음
            val locked = mongoTemplate.updateFirst(
                Query(Criteria.where("_id").`is`(story.storyId.value)),
                Update().inc("version", 1),
                AiStoryMongoDocument::class.java
            ).awaitSingle()
            check(locked.modifiedCount == 1L) { "바꿀 story가 없습니다: ${story.storyId.value}" }

            // 새 scope에는 열린 트랜잭션의 Reactor context 없음
            CoroutineScope(Dispatchers.IO).async { action() }.await()
        }
    }
}
