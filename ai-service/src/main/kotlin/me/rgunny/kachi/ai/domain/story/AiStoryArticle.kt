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
    val exclusion: ArticleExclusion?,
    val split: ArticleSplit
) {
    init {
        require((status == AiStoryArticleStatus.EXCLUDED) == (exclusion != null)) {
            "제외 상태와 제외 기록이 맞지 않습니다: $newsId ($status)"
        }
        require(awaitingSplit == split.awaiting) { "분리 대기 상태와 분리 기록이 맞지 않습니다: $newsId ($status)" }
    }

    val titleKey: StoryTitleKey
        get() = StoryTitleKey.of(title)

    /** 분리 요청의 응답을 기다리는지. */
    val awaitingSplit: Boolean
        get() = status == AiStoryArticleStatus.SPLIT_PENDING

    /** 요약 도중의 실패로 제외됐는지(관리자가 직접 뺀 기사면 거짓). */
    val excludedAutomatically: Boolean
        get() = exclusion != null && exclusion.reason != ArticleExclusionReason.MANUAL

    /**
     * 같은 제목이 이미 있는 기사로 표시한 사본을 만드는 함수.
     */
    fun markRepeated(): AiStoryArticle {
        requireActive()

        return copy(status = AiStoryArticleStatus.REPEATED)
    }

    /**
     * 요약에서 제외한 사본을 만드는 함수.
     */
    fun exclude(exclusion: ArticleExclusion): AiStoryArticle {
        requireActive()

        return copy(status = AiStoryArticleStatus.EXCLUDED, exclusion = exclusion)
    }

    /**
     * 요약에서 제외한 기사를 [storyId]의 요약할 기사로 되돌린 사본을 만드는 함수.
     */
    fun restoreTo(storyId: StoryId, seq: Long): AiStoryArticle {
        requireExcluded()

        return copy(storyId = storyId, seq = seq, status = AiStoryArticleStatus.ACTIVE, exclusion = null)
    }

    /**
     * 제외를 되돌리지 않기로 확인한 사본을 만드는 함수.
     */
    fun acknowledgeExclusion(now: Instant): AiStoryArticle {
        requireExcluded()

        return copy(exclusion = exclusion?.acknowledge(now))
    }

    /**
     * 분리 요청 [requestId]의 응답을 기다리는 사본을 만드는 함수.
     */
    fun awaitSplit(requestId: String, now: Instant): AiStoryArticle {
        requireActive()

        return copy(status = AiStoryArticleStatus.SPLIT_PENDING, split = split.request(requestId, now))
    }

    /**
     * [splitAt]의 분리로 [storyId]에 옮긴 사본을 만드는 함수.
     *
     * 응답을 기다리던 기사는 요약할 기사로 돌아간다.
     */
    fun moveBySplit(storyId: StoryId, seq: Long, splitAt: Instant): AiStoryArticle {
        return copy(
            storyId = storyId,
            seq = seq,
            status = if (awaitingSplit) AiStoryArticleStatus.ACTIVE else status,
            split = ArticleSplit.moved(splitAt)
        )
    }

    /**
     * 분리가 거절되어 [seq]의 요약할 기사로 돌아온 사본을 만드는 함수.
     */
    fun returnFromSplit(seq: Long, reason: SplitRejectionReason): AiStoryArticle {
        check(awaitingSplit) { "분리 응답을 기다리지 않는 기사입니다: $newsId ($status)" }

        return copy(seq = seq, status = AiStoryArticleStatus.ACTIVE, split = split.reject(reason))
    }

    /**
     * 병합으로 [storyId]에 옮긴 사본을 만드는 함수.
     */
    fun moveByMerge(storyId: StoryId, seq: Long): AiStoryArticle = copy(storyId = storyId, seq = seq)

    private fun requireActive() {
        check(status == AiStoryArticleStatus.ACTIVE) { "요약에 싣는 기사만 요약에서 뺄 수 있습니다: $newsId ($status)" }
    }

    private fun requireExcluded() {
        require(status == AiStoryArticleStatus.EXCLUDED) { "요약에서 제외한 기사가 아닙니다: $newsId ($status)" }
    }

    private fun copy(
        storyId: StoryId = this.storyId,
        seq: Long = this.seq,
        status: AiStoryArticleStatus = this.status,
        exclusion: ArticleExclusion? = this.exclusion,
        split: ArticleSplit = this.split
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
            exclusion = exclusion,
            split = split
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
                exclusion = null,
                split = ArticleSplit.NONE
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
            exclusion: ArticleExclusion?,
            split: ArticleSplit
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
                exclusion = exclusion,
                split = split
            )
        }
    }
}
