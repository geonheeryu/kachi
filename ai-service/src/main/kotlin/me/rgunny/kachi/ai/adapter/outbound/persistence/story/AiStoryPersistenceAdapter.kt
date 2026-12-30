package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.aggregation.AggregationUpdate
import org.springframework.data.mongodb.core.aggregation.ArithmeticOperators
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Component
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait

/**
 * story 상태 사본 출력 포트의 MongoDB 구현.
 *
 * 갱신은 _id와 version을 함께 조건으로 거는 교체다. version이 다르면 아무것도 바꾸지 않는다.
 */
@Component
class AiStoryPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val transactionalOperator: TransactionalOperator
) : AiStoryPersistencePort {

    override suspend fun findByStoryId(storyId: StoryId): AiStory? {
        return mongoTemplate.findById(storyId.value, AiStoryMongoDocument::class.java)
            .awaitSingleOrNull()
            ?.toDomain()
    }

    override suspend fun save(story: AiStory): AiStory {
        return mongoTemplate.insert(AiStoryMongoDocument.fromDomain(story))
            .awaitSingle()
            .toDomain()
    }

    override suspend fun update(story: AiStory, expectedVersion: Long): Boolean {
        return mongoTemplate.findAndReplace(
            AiStoryMongoDocument.casQuery(story.storyId, expectedVersion),
            AiStoryMongoDocument.fromDomain(story)
        ).awaitSingleOrNull() != null
    }

    override suspend fun findOldestPendingAt(): Instant? {
        return mongoTemplate.findOne(oldestPendingQuery(), AiStoryMongoDocument::class.java)
            .awaitSingleOrNull()
            ?.oldestPendingAt
    }

    /**
     * 두 story의 CAS 교체와 기사의 소속 이동을 한 트랜잭션으로 쓴다.
     *
     * 어느 한쪽의 version이 어긋나면 전부 되돌리고 false를 돌려준다.
     */
    override suspend fun merge(
        absorbed: AiStory,
        expectedAbsorbedVersion: Long,
        absorbing: AiStory,
        expectedAbsorbingVersion: Long,
        seqOffset: Long
    ): Boolean {
        return transactionalOperator.executeAndAwait { transaction ->
            val absorbedReplaced = mongoTemplate.findAndReplace(
                AiStoryMongoDocument.casQuery(absorbed.storyId, expectedAbsorbedVersion),
                AiStoryMongoDocument.fromDomain(absorbed)
            ).awaitSingleOrNull()
            val absorbingReplaced = mongoTemplate.findAndReplace(
                AiStoryMongoDocument.casQuery(absorbing.storyId, expectedAbsorbingVersion),
                AiStoryMongoDocument.fromDomain(absorbing)
            ).awaitSingleOrNull()

            if (absorbedReplaced == null || absorbingReplaced == null) {
                transaction.setRollbackOnly()
                return@executeAndAwait false
            }

            mongoTemplate.updateMulti(
                Query(AiStoryArticleMongoDocument.activeAfter(absorbed.storyId, absorbed.summarizedThroughSeq)),
                AggregationUpdate.update()
                    .set("storyId").toValue(absorbing.storyId.value)
                    .set("seq").toValue(ArithmeticOperators.valueOf("seq").add(seqOffset)),
                AiStoryArticleMongoDocument::class.java
            ).awaitSingle()

            true
        }
    }
}

/**
 * 격리되지 않은 story 가운데 가장 오래 기다린 미요약 기사를 가진 하나를 찾는 조회문을 만드는 함수.
 *
 * 미요약 기사가 없거나 흡수된 story의 oldestPendingAt은 null이다.
 */
internal fun oldestPendingQuery(): Query {
    return Query(
        Criteria.where("oldestPendingAt").ne(null)
            .and("quarantinedAt").`is`(null)
    )
        .with(Sort.by(Sort.Direction.ASC, "oldestPendingAt"))
        .limit(1)
}
