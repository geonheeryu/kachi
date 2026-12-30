package me.rgunny.kachi.ai.application.port.outbound.story.model

import me.rgunny.kachi.ai.domain.story.AiStoryArticle

/**
 * 기사 사본 하나의 바뀌기 전과 후.
 */
data class StoryArticleChange(
    val before: AiStoryArticle,
    val after: AiStoryArticle
) {
    init {
        require(before.newsId == after.newsId) { "같은 기사의 변경이 아닙니다: ${before.newsId}, ${after.newsId}" }
    }
}
