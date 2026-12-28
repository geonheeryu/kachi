package me.rgunny.kachi.ai.domain.story

import java.time.Instant
import java.util.UUID

/**
 * story에 붙은 기사의 사본.
 *
 * source·title·excerpt·url은 non-blank만 요구한다.
 *
 * @property summarizedInVersion 이 기사가 실린 요약 버전
 * @property repeated 같은 story에 같은 제목이 이미 있어 요약하지 않는 기사
 */
class AiStoryArticle private constructor(
    val newsId: UUID,
    val storyId: StoryId,
    val source: String,
    val title: String,
    val excerpt: String,
    val url: String,
    val publishedAt: Instant,
    val collectedAt: Instant,
    val attachedAt: Instant,
    val summarizedInVersion: Long?,
    val repeated: Boolean
) {

    val pending: Boolean
        get() = summarizedInVersion == null && !repeated

    val titleKey: StoryTitleKey
        get() = StoryTitleKey.of(source, title)

    /**
     * 같은 제목이 이미 있는 기사로 표시한 사본을 만드는 함수.
     */
    fun markRepeated(): AiStoryArticle {
        require(pending) { "미요약 기사만 요약에서 뺄 수 있습니다: $newsId" }

        return copy(repeated = true)
    }

    fun summarizedIn(version: Long): AiStoryArticle {
        require(pending) { "미요약 기사가 아닙니다: $newsId (version=$summarizedInVersion, repeated=$repeated)" }
        require(version >= 1) { "요약 버전은 1 이상이어야 합니다: $version" }

        return copy(summarizedInVersion = version)
    }

    /**
     * 흡수된 story의 미요약 기사를 흡수한 story 소속으로 옮긴 사본을 만드는 함수.
     */
    fun reassign(storyId: StoryId): AiStoryArticle {
        require(pending) { "미요약 기사만 소속을 옮깁니다: $newsId" }

        return copy(storyId = storyId)
    }

    private fun copy(
        storyId: StoryId = this.storyId,
        summarizedInVersion: Long? = this.summarizedInVersion,
        repeated: Boolean = this.repeated
    ): AiStoryArticle {
        return AiStoryArticle(
            newsId = newsId,
            storyId = storyId,
            source = source,
            title = title,
            excerpt = excerpt,
            url = url,
            publishedAt = publishedAt,
            collectedAt = collectedAt,
            attachedAt = attachedAt,
            summarizedInVersion = summarizedInVersion,
            repeated = repeated
        )
    }

    companion object {

        fun create(
            newsId: UUID,
            storyId: StoryId,
            source: String,
            title: String,
            excerpt: String,
            url: String,
            publishedAt: Instant,
            collectedAt: Instant,
            attachedAt: Instant
        ): AiStoryArticle {
            require(source.isNotBlank()) { "기사 출처는 빈 값일 수 없습니다" }
            require(title.isNotBlank()) { "기사 제목은 빈 값일 수 없습니다" }
            require(excerpt.isNotBlank()) { "기사 발췌문은 빈 값일 수 없습니다" }
            require(url.isNotBlank()) { "기사 URL은 빈 값일 수 없습니다" }

            return AiStoryArticle(
                newsId = newsId,
                storyId = storyId,
                source = source,
                title = title.trim(),
                excerpt = excerpt.trim(),
                url = url,
                publishedAt = publishedAt,
                collectedAt = collectedAt,
                attachedAt = attachedAt,
                summarizedInVersion = null,
                repeated = false
            )
        }

        fun restore(
            newsId: UUID,
            storyId: StoryId,
            source: String,
            title: String,
            excerpt: String,
            url: String,
            publishedAt: Instant,
            collectedAt: Instant,
            attachedAt: Instant,
            summarizedInVersion: Long?,
            repeated: Boolean = false
        ): AiStoryArticle {
            return AiStoryArticle(
                newsId = newsId,
                storyId = storyId,
                source = source,
                title = title,
                excerpt = excerpt,
                url = url,
                publishedAt = publishedAt,
                collectedAt = collectedAt,
                attachedAt = attachedAt,
                summarizedInVersion = summarizedInVersion,
                repeated = repeated
            )
        }
    }
}
