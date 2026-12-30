package me.rgunny.kachi.ai.application.service.story

import java.time.Instant
import java.time.Clock
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.RecordStoryArticleUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.RecordStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.RecordStoryArticleResult
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.StoryId
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * story에 붙은 기사를 사본으로 기록하는 유스케이스.
 *
 * 흡수된 story로 온 늦은 기사는 흡수한 story로 귀속을 옮겨 기록한다.
 * 같은 기사의 재전달은 newsId unique가 걸러낸다.
 */
@Service
class RecordStoryArticleService(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val clock: Clock
) : RecordStoryArticleUseCase {

    override suspend fun record(command: RecordStoryArticleCommand): RecordStoryArticleResult {
        repeat(MAX_CAS_ATTEMPTS) {
            val now = Instant.now(clock)
            val story = resolveTarget(command.storyId)
            val targetStoryId = story?.storyId ?: command.storyId

            val article = articleOf(command, story, targetStoryId)

            val replayed = when (recordArticle(command, article, story, now)) {
                RecordStoryArticleOutcome.RECORDED -> false
                RecordStoryArticleOutcome.DUPLICATED -> true
                RecordStoryArticleOutcome.STORY_CHANGED -> return@repeat
            }

            return RecordStoryArticleResult(storyId = targetStoryId, replayed = replayed)
        }

        throw StoryRecordConflictException(storyId = command.storyId, attempts = MAX_CAS_ATTEMPTS)
    }

    /**
     * 흡수 체인을 따라가 기사가 실제로 귀속될 story를 찾는다.
     */
    private suspend fun resolveTarget(storyId: StoryId): AiStory? {
        var current = aiStoryPersistencePort.findByStoryId(storyId) ?: return null
        val visited = mutableSetOf(storyId)

        while (true) {
            val next = current.mergedInto ?: return current
            check(visited.add(next)) { "story 흡수 체인에 순환이 있습니다: ${next.value}" }
            current = aiStoryPersistencePort.findByStoryId(next)
                ?: return null
        }
    }

    private suspend fun recordArticle(
        command: RecordStoryArticleCommand,
        article: AiStoryArticle,
        story: AiStory?,
        now: Instant
    ): RecordStoryArticleOutcome {
        return if (story == null) {
            aiStoryArticlePersistencePort.openStory(
                story = AiStory.open(
                    storyId = article.storyId,
                    keywords = command.storyKeywords,
                    articleCount = command.storyArticleCount,
                    attachedAt = command.attachedAt,
                    now = now
                ),
                article = article
            )
        } else {
            aiStoryArticlePersistencePort.attach(
                article = article,
                story = accepted(command, article, story, now),
                expectedVersion = story.version
            )
        }
    }

    private fun accepted(
        command: RecordStoryArticleCommand,
        article: AiStoryArticle,
        story: AiStory,
        now: Instant
    ): AiStory {
        return if (article.repeated) {
            story.acceptRepeated(
                keywords = command.storyKeywords,
                articleCount = command.storyArticleCount,
                now = now
            )
        } else {
            story.accept(
                keywords = command.storyKeywords,
                articleCount = command.storyArticleCount,
                attachedAt = command.attachedAt,
                now = now
            )
        }
    }

    private suspend fun articleOf(
        command: RecordStoryArticleCommand,
        story: AiStory?,
        targetStoryId: StoryId
    ): AiStoryArticle {
        val article = AiStoryArticle.create(
            newsId = command.newsId,
            storyId = targetStoryId,
            source = command.source,
            title = command.title,
            excerpt = command.excerpt,
            url = command.url,
            publishedAt = command.publishedAt,
            collectedAt = command.collectedAt,
            attachedAt = command.attachedAt
        )
        val titleRepeated = story != null &&
            !story.addsKeyword(command.storyKeywords) &&
            aiStoryArticlePersistencePort.existsTitle(targetStoryId, article.titleKey)

        return if (titleRepeated) article.markRepeated() else article
    }

    private companion object {
        val log = LoggerFactory.getLogger(RecordStoryArticleService::class.java)

        /** CAS 경합 재시도 상한. */
        const val MAX_CAS_ATTEMPTS = 3
    }
}
