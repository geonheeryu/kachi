package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.util.UUID
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import me.rgunny.kachi.ai.adapter.outbound.persistence.staleOnWriteConflict
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.ExcludedArticleCursor
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.application.port.outbound.story.model.WaitingArticles
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.PendingArticles
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StoryTitleKey
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.aggregation.Aggregation
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Component
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait

/**
 * 기사 사본 출력 포트의 MongoDB 구현.
 *
 * 기사 insert와 story 상태 쓰기를 한 트랜잭션으로 묶는다.
 * newsId(_id) 충돌은 재전달 복구로, story version 어긋남은 경합으로 구분해 돌려준다.
 */
@Component
class AiStoryArticlePersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val transactionalOperator: TransactionalOperator
) : AiStoryArticlePersistencePort {

    override suspend fun openStory(story: AiStory, article: AiStoryArticle): RecordStoryArticleOutcome {
        return try {
            staleOnWriteConflict(stale = RecordStoryArticleOutcome.STORY_CHANGED) {
                transactionalOperator.executeAndAwait {
                    mongoTemplate.insert(AiStoryArticleMongoDocument.fromDomain(article)).awaitSingle()
                    mongoTemplate.insert(AiStoryMongoDocument.fromDomain(story)).awaitSingle()
                }

                RecordStoryArticleOutcome.RECORDED
            }
        } catch (error: DuplicateKeyException) {
            duplicatedOutcome(article)
        }
    }

    override suspend fun attach(
        article: AiStoryArticle,
        story: AiStory,
        expectedVersion: Long
    ): RecordStoryArticleOutcome {
        return try {
            staleOnWriteConflict(stale = RecordStoryArticleOutcome.STORY_CHANGED) {
                transactionalOperator.executeAndAwait { transaction ->
                    mongoTemplate.insert(AiStoryArticleMongoDocument.fromDomain(article)).awaitSingle()
                    val replaced = mongoTemplate.findAndReplace(
                        AiStoryMongoDocument.casQuery(story.storyId, expectedVersion),
                        AiStoryMongoDocument.fromDomain(story)
                    ).awaitSingleOrNull()

                    if (replaced == null) {
                        transaction.setRollbackOnly()
                        RecordStoryArticleOutcome.STORY_CHANGED
                    } else {
                        RecordStoryArticleOutcome.RECORDED
                    }
                }
            }
        } catch (error: DuplicateKeyException) {
            duplicatedOutcome(article)
        }
    }

    override suspend fun findActive(
        storyId: StoryId,
        afterSeq: Long,
        throughSeq: Long,
        limit: Int
    ): List<AiStoryArticle> {
        val query = Query(AiStoryArticleMongoDocument.activeAfter(storyId, afterSeq).lte(throughSeq))
            .with(Sort.by(Sort.Direction.ASC, "seq"))
            .limit(limit)

        return find(query)
    }

    override suspend fun countActive(storyId: StoryId, afterSeq: Long, throughSeq: Long): Int {
        val query = Query(AiStoryArticleMongoDocument.activeAfter(storyId, afterSeq).lte(throughSeq))

        return mongoTemplate.count(query, AiStoryArticleMongoDocument::class.java).awaitSingle().toInt()
    }

    override suspend fun findByNewsIds(newsIds: Collection<UUID>): List<AiStoryArticle> {
        return find(Query(Criteria.where("_id").`in`(newsIds)))
    }

    override suspend fun findSplitPending(storyId: StoryId): List<AiStoryArticle> {
        val query = Query(
            Criteria.where("storyId").`is`(storyId.value)
                .and("status").`is`(AiStoryArticleStatus.SPLIT_PENDING.name)
        ).with(Sort.by(Sort.Direction.ASC, "seq"))

        return find(query)
    }

    override suspend fun measurePending(
        storyId: StoryId,
        afterSeq: Long,
        excluding: Collection<UUID>
    ): PendingArticles {
        // 수와 시각이 같은 기사들에서 나오게 하는 한 번의 조회(두 번으로 나누면 그 사이에 붙거나 떠난 기사로 어긋남)
        val aggregation = Aggregation.newAggregation(
            Aggregation.match(AiStoryArticleMongoDocument.activeAfter(storyId, afterSeq).and("_id").nin(excluding)),
            Aggregation.group().count().`as`("count").min("attachedAt").`as`("oldestAttachedAt")
        )

        return mongoTemplate.aggregate(
            aggregation,
            AiStoryArticleMongoDocument::class.java,
            PendingArticlesDocument::class.java
        )
            .next()
            .awaitSingleOrNull()
            ?.let { PendingArticles(count = it.count, oldestAttachedAt = it.oldestAttachedAt) }
            ?: PendingArticles.NONE
    }

    override suspend fun measureSplitPending(): WaitingArticles {
        val oldest = oldestOf(splitPendingQuery(), "split.requestedAt")

        return WaitingArticles(count = count(splitPendingQuery()), oldestSince = oldest?.split?.requestedAt)
    }

    override suspend fun measureUnreviewedExclusions(): WaitingArticles {
        val oldest = oldestOf(unreviewedQuery(), "exclusion.excludedAt")

        return WaitingArticles(count = count(unreviewedQuery()), oldestSince = oldest?.exclusion?.excludedAt)
    }

    override suspend fun findExcluded(
        acknowledged: Boolean,
        after: ExcludedArticleCursor?,
        limit: Int
    ): List<AiStoryArticle> {
        return find(excludedQuery(acknowledged, after, limit))
    }

    override suspend fun existsTitle(storyId: StoryId, titleKey: StoryTitleKey): Boolean {
        val query = Query(
            Criteria.where("storyId").`is`(storyId.value)
                .and("titleKey").`is`(titleKey.value)
                .and("status").`is`(AiStoryArticleStatus.ACTIVE.name)
        )

        return mongoTemplate.exists(query, AiStoryArticleMongoDocument::class.java).awaitSingle()
    }

    private suspend fun oldestOf(query: Query, field: String): AiStoryArticleMongoDocument? {
        return mongoTemplate.findOne(
            query.with(Sort.by(Sort.Direction.ASC, field)).limit(1),
            AiStoryArticleMongoDocument::class.java
        ).awaitSingleOrNull()
    }

    private suspend fun count(query: Query): Int {
        return mongoTemplate.count(query, AiStoryArticleMongoDocument::class.java).awaitSingle().toInt()
    }

    private suspend fun find(query: Query): List<AiStoryArticle> {
        return mongoTemplate.find(query, AiStoryArticleMongoDocument::class.java)
            .collectList()
            .awaitSingle()
            .map { it.toDomain() }
    }

    /**
     * _id 충돌이 기사와 story 가운데 어느 쪽의 것인지를 저장된 기사로 가르는 함수.
     */
    private suspend fun duplicatedOutcome(article: AiStoryArticle): RecordStoryArticleOutcome {
        val saved = mongoTemplate.findById(article.newsId, AiStoryArticleMongoDocument::class.java)
            .awaitSingleOrNull()

        return when (saved?.storyId) {
            null -> RecordStoryArticleOutcome.STORY_CHANGED
            article.storyId.value -> RecordStoryArticleOutcome.DUPLICATED
            else -> RecordStoryArticleOutcome.IN_OTHER_STORY
        }
    }
}

/**
 * 확인 여부가 [acknowledged]인 제외 기사를 [after] 다음부터 최근에 제외한 순으로 찾는 조회문을 만드는 함수.
 */
internal fun excludedQuery(acknowledged: Boolean, after: ExcludedArticleCursor?, limit: Int): Query {
    val criteria = Criteria.where("status").`is`(AiStoryArticleStatus.EXCLUDED.name)
        .and("exclusion.acknowledged").`is`(acknowledged)
    if (after != null) {
        criteria.and("exclusion.excludedAt").lte(after.excludedAt)
            .orOperator(
                Criteria.where("exclusion.excludedAt").lt(after.excludedAt),
                Criteria.where("_id").lt(after.newsId)
            )
    }

    return Query(criteria)
        .with(Sort.by(Sort.Direction.DESC, "exclusion.excludedAt", "_id"))
        .limit(limit)
}

/**
 * 모든 story에서 분리 응답을 기다리는 기사를 고르는 조회문을 만드는 함수.
 */
internal fun splitPendingQuery(): Query {
    return Query(
        Criteria.where("status").`is`(AiStoryArticleStatus.SPLIT_PENDING.name)
            .and("split.requestedAt").ne(null)
    )
}

/**
 * 관리자가 확인하지 않은 제외 기사를 고르는 조회문을 만드는 함수.
 */
internal fun unreviewedQuery(): Query {
    return Query(
        Criteria.where("status").`is`(AiStoryArticleStatus.EXCLUDED.name)
            .and("exclusion.acknowledged").`is`(false)
    )
}
