package me.rgunny.kachi.ai.application.port.inbound.article.model

import me.rgunny.kachi.ai.application.port.outbound.story.model.ExcludedArticleCursor

/**
 * 제외한 기사 한 페이지.
 *
 * @property next 다음 페이지를 읽을 위치(마지막 페이지면 null)
 */
data class FindExcludedArticlesResult(
    val articles: List<StoryArticleSnapshot>,
    val next: ExcludedArticleCursor?
)
