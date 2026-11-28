package me.rgunny.kachi.story.adapter.outbound.persistence.story

import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.story.adapter.outbound.persistence.outbox.StoryOutboxMongoDocument
import me.rgunny.kachi.story.application.port.outbound.story.StoryReorganizePersistencePort
import me.rgunny.kachi.story.application.port.outbound.story.model.ReorganizeOutcome
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryId
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Component
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait

/**
 * story 재편성 쓰기를 한 트랜잭션으로 묶는 출력 포트의 MongoDB 구현.
 *
 * 같은 병합의 outbox unique 충돌은 트랜잭션 전체를 되돌리므로 story와 기사 소속도 남지 않는다.
 * 분리의 outbox unique 충돌은 [DuplicateKeyException]으로 던진다.
 */
@Component
class StoryReorganizePersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val transactionalOperator: TransactionalOperator,
    private val clock: Clock
) : StoryReorganizePersistencePort {

    /**
     * 두 story CAS update, 기사 reassign, outbox insert 순이다.
     * CAS가 0건이면 트랜잭션을 되돌린다.
     */
    override suspend fun merge(
        target: Story,
        source: Story,
        expectedTargetVersion: Long,
        expectedSourceVersion: Long,
        outbox: StoryOutbox
    ): ReorganizeOutcome {
        require(source.mergedInto == target.id) { "다른 story에 흡수된 source입니다: source=${source.mergedInto}, target=${target.id}" }

        return try {
            transactionalOperator.executeAndAwait { transaction ->
                if (!casUpdate(target, expectedTargetVersion) || !casUpdate(source, expectedSourceVersion)) {
                    transaction.setRollbackOnly()
                    return@executeAndAwait ReorganizeOutcome.STORY_CHANGED
                }

                reassignArticles(from = source.id, to = target.id)
                mongoTemplate.insert(StoryOutboxMongoDocument.fromDomain(outbox)).awaitSingle()
                ReorganizeOutcome.REORGANIZED
            }
        } catch (e: DuplicateKeyException) {
            ReorganizeOutcome.STORY_CHANGED
        }
    }

    /**
     * requestId 기록 insert, 원 story CAS update, 새 story insert, 기사 reassign, outbox insert 순이다.
     * requestId가 이미 기록돼 있거나 CAS가 0건이면 트랜잭션을 되돌린다.
     */
    override suspend fun split(
        original: Story,
        expectedVersion: Long,
        newStory: Story,
        movedNewsIds: List<NewsId>,
        outboxes: List<StoryOutbox>,
        requestId: String?
    ): ReorganizeOutcome {
        require(newStory.parentStoryId == original.id) { "원 story의 후속이 아닌 새 story입니다: parent=${newStory.parentStoryId}, original=${original.id}" }

        return transactionalOperator.executeAndAwait { transaction ->
            if (requestId != null && !recordRequest(requestId)) {
                transaction.setRollbackOnly()
                return@executeAndAwait ReorganizeOutcome.REQUEST_ALREADY_PROCESSED
            }
            if (!casUpdate(original, expectedVersion)) {
                transaction.setRollbackOnly()
                return@executeAndAwait ReorganizeOutcome.STORY_CHANGED
            }

            mongoTemplate.insert(StoryMongoDocument.fromDomain(newStory)).awaitSingle()
            reassignArticles(newsIds = movedNewsIds, to = newStory.id)
            insertOutboxes(outboxes)
            ReorganizeOutcome.REORGANIZED
        }
    }

    /**
     * requestId 기록 insert, outbox insert 순이다.
     * requestId가 이미 기록돼 있거나 outbox unique 충돌이 나면 트랜잭션을 되돌리고 [ReorganizeOutcome.REQUEST_ALREADY_PROCESSED]다.
     * 거절 outbox의 eventKey는 requestId를 담고 있어 같은 행이 있으면 그 요청에 이미 답한 것이다.
     */
    override suspend fun rejectSplit(requestId: String, outboxes: List<StoryOutbox>): ReorganizeOutcome {
        return try {
            transactionalOperator.executeAndAwait { transaction ->
                if (!recordRequest(requestId)) {
                    transaction.setRollbackOnly()
                    return@executeAndAwait ReorganizeOutcome.REQUEST_ALREADY_PROCESSED
                }

                insertOutboxes(outboxes)
                ReorganizeOutcome.REORGANIZED
            }
        } catch (e: DuplicateKeyException) {
            ReorganizeOutcome.REQUEST_ALREADY_PROCESSED
        }
    }

    /**
     * [requestId]를 처리한 요청으로 기록한다.
     *
     * 이미 기록돼 있으면 false다.
     */
    private suspend fun recordRequest(requestId: String): Boolean {
        return try {
            mongoTemplate.insert(StorySplitRequestMongoDocument(id = requestId, processedAt = Instant.now(clock))).awaitSingle()
            true
        } catch (e: DuplicateKeyException) {
            false
        }
    }

    private suspend fun casUpdate(story: Story, expectedVersion: Long): Boolean {
        val matched = mongoTemplate.updateFirst(
            StoryMongoDocument.versionQuery(story.id, expectedVersion),
            StoryMongoDocument.fromDomain(story).toTransitionUpdate(),
            StoryMongoDocument::class.java
        ).awaitSingle().matchedCount

        return matched == 1L
    }

    private suspend fun insertOutboxes(outboxes: List<StoryOutbox>) {
        outboxes.forEach { mongoTemplate.insert(StoryOutboxMongoDocument.fromDomain(it)).awaitSingle() }
    }

    private suspend fun reassignArticles(from: StoryId, to: StoryId) {
        mongoTemplate.updateMulti(
            Query.query(Criteria.where(FIELD_STORY_ID).`is`(from.value)),
            Update().set(FIELD_STORY_ID, to.value),
            StoryArticleMongoDocument::class.java
        ).awaitSingle()
    }

    private suspend fun reassignArticles(newsIds: List<NewsId>, to: StoryId) {
        mongoTemplate.updateMulti(
            Query.query(Criteria.where(FIELD_ID).`in`(newsIds.map { it.value })),
            Update().set(FIELD_STORY_ID, to.value),
            StoryArticleMongoDocument::class.java
        ).awaitSingle()
    }

    private companion object {
        const val FIELD_ID = "_id"
        const val FIELD_STORY_ID = "storyId"
    }
}
