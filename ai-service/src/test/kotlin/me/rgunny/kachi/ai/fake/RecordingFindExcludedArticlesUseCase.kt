package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.inbound.article.FindExcludedArticlesUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesQuery
import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesResult

/**
 * 전달받은 조회 조건을 보관하고 [result]를 돌려주는 제외 기사 조회 유스케이스 fake.
 */
class RecordingFindExcludedArticlesUseCase : FindExcludedArticlesUseCase {
    var lastQuery: FindExcludedArticlesQuery? = null
    var result = FindExcludedArticlesResult(articles = emptyList(), next = null)

    override suspend fun find(query: FindExcludedArticlesQuery): FindExcludedArticlesResult {
        lastQuery = query

        return result
    }
}
