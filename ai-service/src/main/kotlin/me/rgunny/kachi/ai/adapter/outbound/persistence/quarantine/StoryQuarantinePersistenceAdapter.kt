package me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine

import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import me.rgunny.kachi.ai.adapter.outbound.persistence.outbox.AiOutboxMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.staleOnWriteConflict
import me.rgunny.kachi.ai.adapter.outbound.persistence.story.AiStoryMongoDocument
import me.rgunny.kachi.ai.application.port.outbound.quarantine.StoryQuarantinePersistencePort
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Component
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait

/**
 * story 격리 출력 포트의 MongoDB 구현.
 *
 * 전량 조회에 페이징이 없다.
 */
@Component
class StoryQuarantinePersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val transactionalOperator: TransactionalOperator
) : StoryQuarantinePersistencePort {

    override suspend fun findLatest(storyId: StoryId): StoryQuarantine? {
        return mongoTemplate.findOne(latestQuarantineQuery(storyId), StoryQuarantineMongoDocument::class.java)
            .awaitSingleOrNull()
            ?.toDomain()
    }

    override suspend fun findAll(status: StoryQuarantineStatus?): List<StoryQuarantine> {
        val query = status
            ?.let { Query(Criteria.where("status").`is`(it.name)) }
            ?: Query()

        return mongoTemplate.find(query, StoryQuarantineMongoDocument::class.java)
            .collectList()
            .awaitSingle()
            .map { it.toDomain() }
    }

    override suspend fun saveQuarantined(
        quarantine: StoryQuarantine,
        story: AiStory,
        expectedStoryVersion: Long,
        outbox: AiOutbox
    ): Boolean {
        return staleOnWriteConflict(stale = false) {
            transactionalOperator.executeAndAwait { transaction ->
                if (!replaceStory(story, expectedStoryVersion)) {
                    transaction.setRollbackOnly()
                    return@executeAndAwait false
                }
                mongoTemplate.insert(StoryQuarantineMongoDocument.fromDomain(quarantine)).awaitSingle()
                mongoTemplate.insert(AiOutboxMongoDocument.fromDomain(outbox)).awaitSingle()

                true
            }
        }
    }

    override suspend fun saveClosed(
        quarantine: StoryQuarantine,
        story: AiStory,
        expectedStoryVersion: Long
    ): Boolean {
        return staleOnWriteConflict(stale = false) {
            transactionalOperator.executeAndAwait { transaction ->
                if (!replaceStory(story, expectedStoryVersion)) {
                    transaction.setRollbackOnly()
                    return@executeAndAwait false
                }
                mongoTemplate.save(StoryQuarantineMongoDocument.fromDomain(quarantine)).awaitSingle()

                true
            }
        }
    }

    private suspend fun replaceStory(story: AiStory, expectedVersion: Long): Boolean {
        return mongoTemplate.findAndReplace(
            AiStoryMongoDocument.casQuery(story.storyId, expectedVersion),
            AiStoryMongoDocument.fromDomain(story)
        ).awaitSingleOrNull() != null
    }
}

/**
 * 한 story의 가장 최근 격리 기록 하나를 찾는 조회문을 만드는 함수.
 */
internal fun latestQuarantineQuery(storyId: StoryId): Query {
    return Query(Criteria.where("storyId").`is`(storyId.value))
        .with(Sort.by(Sort.Direction.DESC, "quarantinedAt"))
        .limit(1)
}
