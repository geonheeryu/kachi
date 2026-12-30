package me.rgunny.kachi.ai.adapter.inbound.web.article.response

import me.rgunny.kachi.ai.adapter.inbound.web.PageCursor
import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesResult

/**
 * 제외한 기사 한 페이지의 응답.
 *
 * @property nextCursor 다음 페이지를 요청할 때 `cursor`로 보내는 값(마지막 페이지면 null)
 */
data class ExcludedArticleListResponse(
    val articles: List<StoryArticleResponse>,
    val nextCursor: String?
) {
    companion object {

        fun from(result: FindExcludedArticlesResult): ExcludedArticleListResponse {
            return ExcludedArticleListResponse(
                articles = result.articles.map(StoryArticleResponse::from),
                nextCursor = result.next?.let { PageCursor(at = it.excludedAt, id = it.newsId).encode() }
            )
        }
    }
}
