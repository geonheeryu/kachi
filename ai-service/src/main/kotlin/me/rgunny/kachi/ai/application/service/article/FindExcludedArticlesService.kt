package me.rgunny.kachi.ai.application.service.article

import me.rgunny.kachi.ai.application.port.inbound.article.FindExcludedArticlesUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesQuery
import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesResult
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.ExcludedArticleCursor
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import org.springframework.stereotype.Service

/**
 * 요약에서 제외한 기사를 최근에 제외한 순으로 나눠 읽는 조회 유스케이스.
 */
@Service
class FindExcludedArticlesService(
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort
) : FindExcludedArticlesUseCase {

    override suspend fun find(query: FindExcludedArticlesQuery): FindExcludedArticlesResult {
        // 다음 페이지가 있는지 알려고 하나 더 읽음
        val found = aiStoryArticlePersistencePort.findExcluded(query.acknowledged, query.after, query.size + 1)
        val page = found.take(query.size)

        return FindExcludedArticlesResult(
            articles = page.map(StoryArticleSnapshot::from),
            next = page.lastOrNull()?.takeIf { found.size > query.size }?.let(::cursorOf)
        )
    }

    private fun cursorOf(article: AiStoryArticle): ExcludedArticleCursor {
        val exclusion = checkNotNull(article.exclusion) { "제외 기록이 없는 기사입니다: ${article.newsId}" }

        return ExcludedArticleCursor(excludedAt = exclusion.excludedAt, newsId = article.newsId)
    }
}
