package me.rgunny.kachi.notification.routing.adapter.inbound.messaging

import me.rgunny.kachi.ai.contract.AiExcludedStoryArticle
import me.rgunny.kachi.ai.contract.AiFailedStoryArticle
import me.rgunny.kachi.ai.contract.AiLlmAttempt
import me.rgunny.kachi.ai.contract.AiStoryArticleExclusionReason
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.ArticleExclusionReason
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.ExcludedArticle
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.FailedArticle
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.LlmAttempt

/**
 * 격리와 기사 제외 계약의 기사를 routing의 기사 모델로 옮기는 Mapper.
 */
internal object AiStoryArticleMapper {

    fun toFailedArticle(article: AiFailedStoryArticle): FailedArticle {
        return FailedArticle(
            title = article.title,
            source = article.source,
            url = article.url,
            attempts = toAttempts(article.attempts),
        )
    }

    fun toExcludedArticle(article: AiExcludedStoryArticle): ExcludedArticle {
        return ExcludedArticle(
            title = article.title,
            source = article.source,
            url = article.url,
            reason = toReason(article.reason),
            attempts = toAttempts(article.attempts),
        )
    }

    private fun toAttempts(attempts: List<AiLlmAttempt>): List<LlmAttempt> {
        return attempts.map { LlmAttempt(model = it.model, failureCode = it.failureCode, httpStatus = it.httpStatus) }
    }

    private fun toReason(reason: AiStoryArticleExclusionReason): ArticleExclusionReason {
        return when (reason) {
            AiStoryArticleExclusionReason.INPUT_FAILURE -> ArticleExclusionReason.INPUT_FAILURE
            AiStoryArticleExclusionReason.INVALID_DRAFT -> ArticleExclusionReason.INVALID_DRAFT
        }
    }
}
