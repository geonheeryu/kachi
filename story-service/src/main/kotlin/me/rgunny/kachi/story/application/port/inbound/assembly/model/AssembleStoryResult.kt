package me.rgunny.kachi.story.application.port.inbound.assembly.model

import me.rgunny.kachi.story.domain.LinkDecision
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.StoryId

/**
 * 기사가 어느 story에 어떤 판정으로 붙었는지.
 *
 * [storyArticleCount]는 조립 뒤 그 story의 기사 수다.
 * 재전달은 story를 읽지 않아 기사 수가 없다.
 */
data class AssembleStoryResult(
    val newsId: NewsId,
    val storyId: StoryId,
    val decision: LinkDecision,
    val replayed: Boolean,
    val storyArticleCount: Int?
) {
    init {
        require((storyArticleCount == null) == replayed) {
            "재전달 여부와 기사 수의 유무가 맞지 않습니다: replayed=$replayed, storyArticleCount=$storyArticleCount"
        }
        require(storyArticleCount == null || storyArticleCount >= 1) {
            "story의 기사 수는 1 이상이어야 합니다: $storyArticleCount"
        }
    }
}
