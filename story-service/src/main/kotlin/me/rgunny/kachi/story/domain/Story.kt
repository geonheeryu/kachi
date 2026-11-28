package me.rgunny.kachi.story.domain

import java.time.Instant

/**
 * 같은 사건을 다루는 기사 묶음.
 *
 * 구성 기사의 사본은 [StoryArticle]이 갖고, 여기는 기사들에서 파생한 상태만 둔다.
 * [centroid]는 구성 기사 임베딩의 산술 평균, [keywords]는 구성 기사 키워드의 합집합, [lastArticleAt]은 가장 늦은 발행 시각이다.
 * [noMergeWith]는 자동 분리로 갈라진 상대 story이고, 병합 job은 이 쌍을 합치지 않는다.
 * 상대가 다른 story에 흡수됐으면 `mergedInto`를 끝까지 따라간 story가 금지 상대다.
 * [autoSplitDisabled]는 운영자가 병합한 story라는 표시이고, true면 분리 요청을 거절한다.
 *
 * ```
 * OPEN -> OPEN    (attach, absorb, absorbByOperator, recompose, recomposeAfterAutoSplit)
 * OPEN -> CLOSED  (close)
 * OPEN -> CLOSED  (mergeInto, mergedInto = 흡수한 story)
 * ```
 *
 * 불변이며 전이 메서드는 [version]을 하나 올린 새 인스턴스를 반환한다. 저장소는 직전 version을 조건으로 쓴다.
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

        /** 첫 기사로 story를 연다. */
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

    /** 병합 대상이 될 수 있는지. 열려 있고 상한 아래여야 한다. */
    fun acceptsMore(maxArticles: Int): Boolean {
        require(maxArticles >= 1) { "story 기사 상한은 1 이상이어야 합니다: $maxArticles" }

        return status == StoryStatus.OPEN && articleCount < maxArticles
    }

    /**
     * 병합 job이 [other]와 합치면 안 되는지.
     *
     * [survivorIds]는 흡수된 story의 id에서 `mergedInto`를 끝까지 따라간 story의 id로 가는 대응이고, 여기에 없는 id는 그 id 그대로 본다.
     * 둘 중 한쪽이라도 [noMergeWith]를 [survivorIds]로 바꾼 집합에 상대를 가지면 true다.
     * 바꾼 결과가 자기 자신인 항목은 금지 상대로 세지 않는다.
     */
    fun mergeBlockedWith(other: Story, survivorIds: Map<StoryId, StoryId>): Boolean {
        return other.id in mergeBlockedIds(survivorIds) || id in other.mergeBlockedIds(survivorIds)
    }

    /**
     * 기사 한 건을 붙인다.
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
     * story를 닫는다.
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

    /** 다른 story에 흡수된다. */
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
     * 구성 기사 전체에서 파생 상태를 다시 계산한다.
     *
     * [articles]는 분리 뒤 이 story에 남는(또는 새로 속하는) 기사 전체다.
     * [noMergeWith]는 바뀌지 않는다.
     */
    fun recompose(articles: List<StoryArticle>, now: Instant): Story {
        return recomposed(articles, noMergeWith)
    }

    /**
     * 자동 분리의 한쪽으로서 파생 상태를 다시 계산하고 갈라진 상대를 [noMergeWith]에 넣는다.
     *
     * [articles]는 분리 뒤 이 story에 남는(또는 새로 속하는) 기사 전체이고, [counterpart]는 갈라진 상대 story다.
     */
    fun recomposeAfterAutoSplit(articles: List<StoryArticle>, counterpart: StoryId, now: Instant): Story {
        require(counterpart != id) { "story는 자기 자신에게서 분리될 수 없습니다: $id" }

        return recomposed(articles, noMergeWith + counterpart)
    }

    /**
     * 병합 job으로 다른 story를 흡수한다.
     *
     * [noMergeWith]는 두 story의 합집합에서 두 story의 id를 뺀 값이고, [autoSplitDisabled]는 둘 중 하나라도 true면 true다.
     */
    fun absorb(other: Story, now: Instant): Story {
        return absorbed(other, autoSplitDisabled || other.autoSplitDisabled)
    }

    /**
     * 운영자 병합으로 다른 story를 흡수한다.
     *
     * [noMergeWith]는 [absorb]와 같고 [autoSplitDisabled]는 true가 된다.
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
