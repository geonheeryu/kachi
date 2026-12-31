package me.rgunny.kachi.ai.application.port.inbound.article

import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesQuery
import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesResult

/**
 * 요약에서 제외한 기사를 나눠 조회하는 입력 포트.
 */
interface FindExcludedArticlesUseCase {
    suspend fun find(query: FindExcludedArticlesQuery): FindExcludedArticlesResult
}
