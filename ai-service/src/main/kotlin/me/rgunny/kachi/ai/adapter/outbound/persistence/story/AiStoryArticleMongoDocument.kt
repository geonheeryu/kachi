package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.CompoundIndexes
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query

/**
 * 기사 사본의 MongoDB Document.
 *
 * _id는 newsId이며 기사 한 건은 story 하나에만 속한다.
 * seq index는 한 story에서 같은 일련번호가 두 번 매겨지지 않게 한다.
 * status index는 요약할 기사 조회(seq 오름차순)에, title index는 같은 제목의 조회에 쓰인다.
 * excluded index는 제외한 기사의 목록과 집계에, split pending index는 분리 응답을 기다리는 기사의 집계에 쓰인다.
 */
@Document(collection = "story_articles")
@CompoundIndexes(
    CompoundIndex(
        name = "ux_story_articles_story_seq",
        def = "{'storyId': 1, 'seq': 1}",
        unique = true
    ),
    // equality(storyId, status) 뒤 range와 sort(seq) 순서(ESR)
    CompoundIndex(
        name = "ix_story_articles_story_status_seq",
        def = "{'storyId': 1, 'status': 1, 'seq': 1}"
    ),
    CompoundIndex(
        name = "ix_story_articles_story_title_key",
        def = "{'storyId': 1, 'titleKey': 1}"
    ),
    CompoundIndex(
        name = "ix_story_articles_excluded",
        def = "{'exclusion.acknowledged': 1, 'exclusion.excludedAt': -1, '_id': -1}",
        partialFilter = "{'status': 'EXCLUDED'}"
    ),
    CompoundIndex(
        name = "ix_story_articles_split_pending",
        def = "{'split.requestedAt': 1}",
        partialFilter = "{'status': 'SPLIT_PENDING'}"
    )
)
data class AiStoryArticleMongoDocument(
    @Id
    val id: UUID,
    val storyId: UUID,
    val seq: Long,
    val source: String,
    val title: String,
    val excerpt: String,
    val url: String,
    val publishedAt: Instant,
    val collectedAt: Instant,
    val attachedAt: Instant,
    val status: AiStoryArticleStatus,
    val exclusion: ArticleExclusionMongoDocument?,
    val split: ArticleSplitMongoDocument,
    val titleKey: String
) {

    fun toDomain(): AiStoryArticle {
        return AiStoryArticle.restore(
            newsId = id,
            storyId = StoryId.of(storyId),
            seq = seq,
            source = source,
            title = title,
            excerpt = excerpt,
            url = url,
            publishedAt = publishedAt,
            collectedAt = collectedAt,
            attachedAt = attachedAt,
            status = status,
            exclusion = exclusion?.toDomain(),
            split = split.toDomain()
        )
    }

    companion object {
        fun fromDomain(article: AiStoryArticle): AiStoryArticleMongoDocument {
            return AiStoryArticleMongoDocument(
                id = article.newsId,
                storyId = article.storyId.value,
                seq = article.seq,
                source = article.source,
                title = article.title,
                excerpt = article.excerpt,
                url = article.url,
                publishedAt = article.publishedAt,
                collectedAt = article.collectedAt,
                attachedAt = article.attachedAt,
                status = article.status,
                exclusion = article.exclusion?.let(ArticleExclusionMongoDocument::fromDomain),
                split = ArticleSplitMongoDocument.fromDomain(article.split),
                titleKey = article.titleKey.value
            )
        }

        /**
         * story에서 [afterSeq] 뒤의 요약할 기사를 고르는 조건을 만드는 함수.
         */
        fun activeAfter(storyId: StoryId, afterSeq: Long): Criteria {
            return Criteria.where("storyId").`is`(storyId.value)
                .and("status").`is`(AiStoryArticleStatus.ACTIVE.name)
                .and("seq").gt(afterSeq)
        }

        /**
         * 병합이 story에서 함께 옮기는 [afterSeq] 뒤의 기사(요약할 기사와 제외한 기사)를 고르는 조건을 만드는 함수.
         */
        fun movedByMergeAfter(storyId: StoryId, afterSeq: Long): Criteria {
            return Criteria.where("storyId").`is`(storyId.value)
                .and("status").`in`(AiStoryArticleStatus.ACTIVE.name, AiStoryArticleStatus.EXCLUDED.name)
                .and("seq").gt(afterSeq)
        }

        /**
         * 저장된 기사가 [article]을 읽은 때와 자리, 상태, 제외의 확인 여부가 같을 때만 고르는 CAS 조회문을 만드는 함수.
         */
        fun casQuery(article: AiStoryArticle): Query {
            return Query(
                Criteria.where("_id").`is`(article.newsId)
                    .and("storyId").`is`(article.storyId.value)
                    .and("seq").`is`(article.seq)
                    .and("status").`is`(article.status.name)
                    .and("exclusion.acknowledged").`is`(article.exclusion?.let { it.acknowledgedAt != null })
            )
        }
    }
}
