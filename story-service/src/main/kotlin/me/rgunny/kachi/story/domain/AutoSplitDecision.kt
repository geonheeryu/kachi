package me.rgunny.kachi.story.domain

/**
 * 분리 요청 하나에 대한 판정 결과.
 *
 * [movedNewsIds]는 새 story로 옮길 기사이고 비어 있을 수 있다.
 * [rejectedNewsIds]는 사유별로 거절한 기사이고 빈 집합을 값으로 갖지 않는다.
 * 요청된 newsId는 빠짐없이 둘 중 한 곳에만 든다.
 */
class AutoSplitDecision private constructor(
    val movedNewsIds: Set<NewsId>,
    val rejectedNewsIds: Map<SplitRejectionReason, Set<NewsId>>
) {
    /** 옮길 기사가 있는지. */
    val accepted: Boolean
        get() = movedNewsIds.isNotEmpty()

    companion object {

        /**
         * 분리 요청을 판정한다.
         *
         * [articles]는 [story]의 기사 전체이고, [thetaHigh]는 병합 job이 쓰는 기사 쌍 평균 코사인 임계값이다.
         * [requestedNewsIds]가 비어 있거나 [articles]에 다른 story의 기사가 있으면 [IllegalArgumentException]을 던진다.
         */
        fun decide(
            story: Story,
            articles: List<StoryArticle>,
            requestedNewsIds: Set<NewsId>,
            thetaHigh: Double
        ): AutoSplitDecision {
            require(requestedNewsIds.isNotEmpty()) { "분리 요청은 기사를 하나 이상 가져야 합니다: story=${story.id}" }
            require(articles.all { it.storyId == story.id }) { "다른 story의 기사가 있습니다: story=${story.id}" }

            // 1. 흡수된 story의 요청은 전부 거절한다.
            if (story.status == StoryStatus.CLOSED && story.mergedInto != null) {
                return rejected(mapOf(SplitRejectionReason.STORY_MERGED to requestedNewsIds))
            }
            // 2. 닫힌 story의 요청은 전부 거절한다.
            if (story.status == StoryStatus.CLOSED) {
                return rejected(mapOf(SplitRejectionReason.STORY_CLOSED to requestedNewsIds))
            }
            // 3. story에 없는 기사를 거절하고 남은 기사만 판정한다.
            val (moving, remaining) = articles.partition { it.newsId in requestedNewsIds }
            val inStory = moving.map { it.newsId }.toSet()
            val notInStory = requestedNewsIds - inStory
            if (inStory.isEmpty()) {
                return rejected(mapOf(SplitRejectionReason.NOT_IN_STORY to notInStory))
            }
            // 4. 자동 분리를 막아 둔 story면 거절한다.
            if (story.autoSplitDisabled) {
                return rejected(notInStory, SplitRejectionReason.AUTO_SPLIT_DISABLED, inStory)
            }
            // 5. story의 기사 전부를 떼는 요청은 거절한다.
            if (remaining.isEmpty()) {
                return rejected(notInStory, SplitRejectionReason.ALL_ARTICLES, inStory)
            }
            // 6. 옮길 기사들과 남는 기사들의 기사 쌍 평균 코사인이 임계값 이상이면 거절하고, 미만이면 옮긴다.
            val similarity = Embedding.meanOf(moving.map { it.embedding })
                .meanPairCosine(Embedding.meanOf(remaining.map { it.embedding }))
            if (similarity >= thetaHigh) {
                return rejected(notInStory, SplitRejectionReason.TOO_SIMILAR, inStory)
            }

            return AutoSplitDecision(
                movedNewsIds = inStory,
                rejectedNewsIds = notInStoryRejection(notInStory)
            )
        }

        private fun rejected(
            notInStory: Set<NewsId>,
            reason: SplitRejectionReason,
            newsIds: Set<NewsId>
        ): AutoSplitDecision {
            return rejected(notInStoryRejection(notInStory) + (reason to newsIds))
        }

        private fun rejected(rejectedNewsIds: Map<SplitRejectionReason, Set<NewsId>>): AutoSplitDecision {
            return AutoSplitDecision(
                movedNewsIds = emptySet(),
                rejectedNewsIds = rejectedNewsIds
            )
        }

        private fun notInStoryRejection(notInStory: Set<NewsId>): Map<SplitRejectionReason, Set<NewsId>> {
            if (notInStory.isEmpty()) {
                return emptyMap()
            }

            return mapOf(SplitRejectionReason.NOT_IN_STORY to notInStory)
        }
    }
}
