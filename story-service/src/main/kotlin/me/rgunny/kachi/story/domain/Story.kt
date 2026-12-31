package me.rgunny.kachi.story.domain

import java.time.Instant

/**
 * 같은 사건을 다루는 기사 묶음.
 */
class Story private constructor(
    val id: StoryId,
    val status: StoryStatus,
    val centroid: Embedding,
    val articleCount: Int,
    val keywords: Set<StoryKeyword>,
    val openedAt: Instant,
    val lastArticleAt: Instant,
    val closedAt: Instant?,
    val parentStoryId: StoryId?,
    val mergedInto: StoryId?,
    val noMergeWith: Set<StoryId>,
    val autoSplitDisabled: Boolean,
    val version: Long
) {
    companion object {

        /** 첫 기사로 story를 여는 함수. */
        fun open(first: StoryArticle, now: Instant, parentStoryId: StoryId? = null): Story {
            require(parentStoryId != first.storyId) { "story는 자기 자신의 후속일 수 없습니다: $parentStoryId" }

            return Story(
                id = first.storyId,
                status = StoryStatus.OPEN,
                centroid = first.embedding,
                articleCount = 1,
                keywords = first.matchedKeywords.toSet(),
                openedAt = now,
                lastArticleAt = first.publishedAt,
                closedAt = null,
                parentStoryId = parentStoryId,
                mergedInto = null,
                noMergeWith = emptySet(),
                autoSplitDisabled = false,
                version = 0
            )
        }

        fun restore(
            id: StoryId,
            status: StoryStatus,
            centroid: Embedding,
            articleCount: Int,
            keywords: Set<StoryKeyword>,
            openedAt: Instant,
            lastArticleAt: Instant,
            closedAt: Instant?,
            parentStoryId: StoryId?,
            mergedInto: StoryId?,
            noMergeWith: Set<StoryId>,
            autoSplitDisabled: Boolean,
            version: Long
        ): Story {
            require(articleCount >= 1) { "story는 기사를 하나 이상 가져야 합니다: $articleCount" }
            require(keywords.isNotEmpty()) { "story는 키워드를 하나 이상 가져야 합니다" }
            require(version >= 0) { "story version은 0 이상이어야 합니다: $version" }
            require((status == StoryStatus.CLOSED) == (closedAt != null)) { "closedAt은 CLOSED 상태에서만 존재해야 합니다" }
            require(mergedInto == null || status == StoryStatus.CLOSED) { "흡수된 story는 CLOSED여야 합니다" }
            require(mergedInto != id) { "story는 자기 자신에 흡수될 수 없습니다: $id" }
            require(parentStoryId != id) { "story는 자기 자신의 후속일 수 없습니다: $id" }
            require(id !in noMergeWith) { "story는 자기 자신을 병합 금지 상대로 둘 수 없습니다: $id" }

            return Story(
                id = id,
                status = status,
                centroid = centroid,
                articleCount = articleCount,
                keywords = keywords,
                openedAt = openedAt,
                lastArticleAt = lastArticleAt,
                closedAt = closedAt,
                parentStoryId = parentStoryId,
                mergedInto = mergedInto,
                noMergeWith = noMergeWith,
                autoSplitDisabled = autoSplitDisabled,
                version = version
            )
        }
    }

    /** 열려 있고 기사 수가 [maxArticles] 미만인지 판정하는 함수. */
    fun acceptsMore(maxArticles: Int): Boolean {
        require(maxArticles >= 1) { "story 기사 상한은 1 이상이어야 합니다: $maxArticles" }

        return status == StoryStatus.OPEN && articleCount < maxArticles
    }

    /**
     * 병합 job이 [other]와 합치면 안 되는 쌍인지 판정하는 함수(흡수된 금지 상대는 [survivorIds]의 살아남은 story로 봄).
     */
    fun mergeBlockedWith(other: Story, survivorIds: Map<StoryId, StoryId>): Boolean {
        return other.id in mergeBlockedIds(survivorIds) || id in other.mergeBlockedIds(survivorIds)
    }

    /**
     * 기사 한 건을 붙이는 함수.
     */
    fun attach(article: StoryArticle, now: Instant): Story {
        requireOpen("기사를 붙일")
        require(article.storyId == id) { "다른 story의 기사입니다: article=${article.storyId}, story=$id" }

        return copy(
            centroid = centroid.meanWith(article.embedding, articleCount, 1),
            articleCount = articleCount + 1,
            keywords = keywords + article.matchedKeywords,
            lastArticleAt = maxOf(lastArticleAt, article.publishedAt),
            noMergeWith = noMergeWith,
            autoSplitDisabled = autoSplitDisabled,
            version = version + 1
        )
    }

    /**
     * story를 닫는 함수.
     */
    fun close(now: Instant): Story {
        requireOpen("닫을")

        return copy(
            status = StoryStatus.CLOSED,
            closedAt = now,
            noMergeWith = noMergeWith,
            autoSplitDisabled = autoSplitDisabled,
            version = version + 1
        )
    }

    /** 다른 story에 흡수되며 닫히는 함수. */
    fun mergeInto(target: Story, now: Instant): Story {
        requireOpen("흡수될")
        require(target.id != id) { "story는 자기 자신에 흡수될 수 없습니다: $id" }
        require(target.status == StoryStatus.OPEN) { "닫힌 story에는 흡수될 수 없습니다: ${target.id}" }

        return copy(
            status = StoryStatus.CLOSED,
            closedAt = now,
            mergedInto = target.id,
            noMergeWith = noMergeWith,
            autoSplitDisabled = autoSplitDisabled,
            version = version + 1
        )
    }

    /**
     * 구성 기사 전체인 [articles]로 파생 상태를 다시 계산하는 함수.
     */
    fun recompose(articles: List<StoryArticle>, now: Instant): Story {
        return recomposed(articles, noMergeWith)
    }

    /**
     * 자동 분리 뒤의 구성 기사 전체로 파생 상태를 다시 계산하고 갈라진 상대를 [noMergeWith]에 넣는 함수.
     */
    fun recomposeAfterAutoSplit(articles: List<StoryArticle>, counterpart: StoryId, now: Instant): Story {
        require(counterpart != id) { "story는 자기 자신에게서 분리될 수 없습니다: $id" }

        return recomposed(articles, noMergeWith + counterpart)
    }

    /**
     * 병합 job으로 다른 story를 흡수하는 함수.
     */
    fun absorb(other: Story, now: Instant): Story {
        return absorbed(other, autoSplitDisabled || other.autoSplitDisabled)
    }

    /**
     * 운영자 병합으로 다른 story를 흡수하고 이후의 자동 분리를 막는 함수.
     */
    fun absorbByOperator(other: Story, now: Instant): Story {
        return absorbed(other, autoSplitDisabled = true)
    }

    private fun recomposed(articles: List<StoryArticle>, noMergeWith: Set<StoryId>): Story {
        requireOpen("재구성할")
        require(articles.isNotEmpty()) { "story는 기사를 하나 이상 가져야 합니다" }
        require(articles.all { it.storyId == id }) { "다른 story의 기사가 있습니다: story=$id" }

        return copy(
            centroid = Embedding.meanOf(articles.map { it.embedding }),
            articleCount = articles.size,
            keywords = articles.flatMap { it.matchedKeywords }.toSet(),
            lastArticleAt = articles.maxOf { it.publishedAt },
            noMergeWith = noMergeWith,
            autoSplitDisabled = autoSplitDisabled,
            version = version + 1
        )
    }

    private fun absorbed(other: Story, autoSplitDisabled: Boolean): Story {
        requireOpen("흡수할")
        require(other.id != id) { "story는 자기 자신을 흡수할 수 없습니다: $id" }
        require(other.status == StoryStatus.OPEN) { "닫힌 story는 흡수할 수 없습니다: ${other.id}" }

        return copy(
            centroid = centroid.meanWith(other.centroid, articleCount, other.articleCount),
            articleCount = articleCount + other.articleCount,
            keywords = keywords + other.keywords,
            lastArticleAt = maxOf(lastArticleAt, other.lastArticleAt),
            noMergeWith = noMergeWith + other.noMergeWith - id - other.id,
            autoSplitDisabled = autoSplitDisabled,
            version = version + 1
        )
    }

    private fun mergeBlockedIds(survivorIds: Map<StoryId, StoryId>): Set<StoryId> {
        return noMergeWith.map { survivorIds[it] ?: it }.toSet() - id
    }

    private fun requireOpen(action: String) {
        check(status == StoryStatus.OPEN) { "OPEN story만 $action 수 있습니다: $status" }
    }

    private fun copy(
        status: StoryStatus = this.status,
        centroid: Embedding = this.centroid,
        articleCount: Int = this.articleCount,
        keywords: Set<StoryKeyword> = this.keywords,
        lastArticleAt: Instant = this.lastArticleAt,
        closedAt: Instant? = this.closedAt,
        mergedInto: StoryId? = this.mergedInto,
        noMergeWith: Set<StoryId>,
        autoSplitDisabled: Boolean,
        version: Long = this.version
    ): Story {
        return Story(
            id = id,
            status = status,
            centroid = centroid,
            articleCount = articleCount,
            keywords = keywords,
            openedAt = openedAt,
            lastArticleAt = lastArticleAt,
            closedAt = closedAt,
            parentStoryId = parentStoryId,
            mergedInto = mergedInto,
            noMergeWith = noMergeWith,
            autoSplitDisabled = autoSplitDisabled,
            version = version
        )
    }
}
