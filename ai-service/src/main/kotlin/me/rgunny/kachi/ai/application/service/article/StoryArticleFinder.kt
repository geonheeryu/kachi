package me.rgunny.kachi.ai.application.service.article

import java.util.UUID
import me.rgunny.kachi.ai.application.exception.StoryArticleNotExcludedException
import me.rgunny.kachi.ai.application.exception.StoryArticleNotFoundException
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import org.springframework.stereotype.Component

/**
 * 운영 요청이 가리킨 기사와 그 기사가 놓인 story를 찾는 finder.
 */
@Component
class StoryArticleFinder(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort
) {

    /**
     * [newsId]의 기사를 찾고, 없으면 [StoryArticleNotFoundException]을 던지는 함수.
     */
    suspend fun findArticle(newsId: UUID): AiStoryArticle {
        return aiStoryArticlePersistencePort.findByNewsIds(listOf(newsId)).firstOrNull()
            ?: throw StoryArticleNotFoundException(newsId)
    }

    /**
     * 요약에서 제외한 [newsId]의 기사를 찾고, 제외되지 않았으면 [StoryArticleNotExcludedException]을 던지는 함수.
     */
    suspend fun findExcluded(newsId: UUID): AiStoryArticle {
        val article = findArticle(newsId)
        if (article.status != AiStoryArticleStatus.EXCLUDED) {
            throw StoryArticleNotExcludedException(newsId, article.status)
        }

        return article
    }

    /**
     * [article]이 놓인 story를 찾는 함수.
     */
    suspend fun storyOf(article: AiStoryArticle): AiStory {
        return checkNotNull(aiStoryPersistencePort.findByStoryId(article.storyId)) {
            "기사가 놓인 story 상태가 없습니다: ${article.storyId.value}"
        }
    }
}
