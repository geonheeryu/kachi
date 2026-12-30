package me.rgunny.kachi.ai.adapter.monitoring

import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus

/**
 * 새로 저장한 기사 사본과 이미 있어 버린 기사를 세는 [AiStoryArticlePersistencePort] 데코레이터.
 */
class MeteredAiStoryArticlePersistencePort(
    private val delegate: AiStoryArticlePersistencePort,
    private val metrics: StoryArticleMetrics
) : AiStoryArticlePersistencePort by delegate {

    override suspend fun openStory(story: AiStory, article: AiStoryArticle): RecordStoryArticleOutcome {
        return recorded(article, delegate.openStory(story, article))
    }

    override suspend fun attach(
        article: AiStoryArticle,
        story: AiStory,
        expectedVersion: Long
    ): RecordStoryArticleOutcome {
        return recorded(article, delegate.attach(article, story, expectedVersion))
    }

    private fun recorded(article: AiStoryArticle, outcome: RecordStoryArticleOutcome): RecordStoryArticleOutcome {
        when (outcome) {
            RecordStoryArticleOutcome.RECORDED ->
                metrics.recordRecorded(repeated = article.status == AiStoryArticleStatus.REPEATED)
            RecordStoryArticleOutcome.DUPLICATED -> metrics.recordDuplicated(otherStory = false)
            RecordStoryArticleOutcome.IN_OTHER_STORY -> metrics.recordDuplicated(otherStory = true)
            RecordStoryArticleOutcome.STORY_CHANGED -> Unit
        }

        return outcome
    }
}
