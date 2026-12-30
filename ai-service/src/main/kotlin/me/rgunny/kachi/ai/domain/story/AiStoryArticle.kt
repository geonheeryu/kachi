package me.rgunny.kachi.ai.domain.story

import java.time.Instant
import java.util.UUID

/**
 * story에 붙은 기사의 사본.
 *
 * source·title·excerpt·url은 non-blank만 요구한다.
 *
 * @property seq story 안에서 기사에 매긴 일련번호
 * @property exclusion 요약에서 제외한 기록(제외된 기사가 아니면 null)
 */
class AiStoryArticle private constructor(
    val newsId: UUID,
    val storyId: StoryId,
    val seq: Long,
    val source: String,
    val title: String,
    val excerpt: String,
    val url: String,
    val publishedAt: Instant,
    val collectedAt: Instant,
    val attachedAt: Instant,
    val status: AiStoryArticleStatus,
    val exclusion: ArticleExclusion?
) {
    init {
        require((status == AiStoryArticleStatus.EXCLUDED) == (exclusion != null)) {
            "제외 상태와 제외 기록이 맞지 않습니다: $newsId ($status)"
        }
    }

    val titleKey: StoryTitleKey
        get() = StoryTitleKey.of(title)

    /**
     * 같은 제목이 이미 있는 기사로 표시한 사본을 만드는 함수.
     */
    fun markRepeated(): AiStoryArticle {
        requireActive()

        return copy(status = AiStoryArticleStatus.REPEATED, exclusion = null)
    }

    /**
     * 요약에서 제외한 사본을 만드는 함수.
     */
    fun exclude(exclusion: ArticleExclusion): AiStoryArticle {
        requireActive()

        return copy(status = AiStoryArticleStatus.EXCLUDED, exclusion = exclusion)
    }

    private fun requireActive() {
        check(status == AiStoryArticleStatus.ACTIVE) { "요약에 싣는 기사만 요약에서 뺄 수 있습니다: $newsId ($status)" }
    }

    private fun copy(status: AiStoryArticleStatus, exclusion: ArticleExclusion?): AiStoryArticle {
        return AiStoryArticle(
            newsId = newsId,
            storyId = storyId,
            seq = seq,
            source = source,
            title = title,
            excerpt = excerpt,
            url = url,
            publishedAt = publishedAt,
            collectedAt = collectedAt,
            attachedAt = attachedAt,
            status = status,
            exclusion = exclusion
        )
    }

    companion object {

        fun create(
            newsId: UUID,
            storyId: StoryId,
            seq: Long,
            source: String,
            title: String,
            excerpt: String,
            url: String,
            publishedAt: Instant,
            collectedAt: Instant,
            attachedAt: Instant
        ): AiStoryArticle {
            require(seq >= 1) { "기사 일련번호는 1 이상이어야 합니다: $seq" }
            require(source.isNotBlank()) { "기사 출처는 빈 값일 수 없습니다" }
            require(title.isNotBlank()) { "기사 제목은 빈 값일 수 없습니다" }
            require(excerpt.isNotBlank()) { "기사 발췌문은 빈 값일 수 없습니다" }
            require(url.isNotBlank()) { "기사 URL은 빈 값일 수 없습니다" }

            return AiStoryArticle(
                newsId = newsId,
                storyId = storyId,
                seq = seq,
                source = source,
                title = title.trim(),
                excerpt = excerpt.trim(),
                url = url,
                publishedAt = publishedAt,
                collectedAt = collectedAt,
                attachedAt = attachedAt,
                status = AiStoryArticleStatus.ACTIVE,
                exclusion = null
            )
        }

        fun restore(
            newsId: UUID,
            storyId: StoryId,
            seq: Long,
            source: String,
            title: String,
            excerpt: String,
            url: String,
            publishedAt: Instant,
            collectedAt: Instant,
            attachedAt: Instant,
            status: AiStoryArticleStatus,
            exclusion: ArticleExclusion?
        ): AiStoryArticle {
            return AiStoryArticle(
                newsId = newsId,
                storyId = storyId,
                seq = seq,
                source = source,
                title = title,
                excerpt = excerpt,
                url = url,
                publishedAt = publishedAt,
                collectedAt = collectedAt,
                attachedAt = attachedAt,
                status = status,
                exclusion = exclusion
            )
        }
    }
}
