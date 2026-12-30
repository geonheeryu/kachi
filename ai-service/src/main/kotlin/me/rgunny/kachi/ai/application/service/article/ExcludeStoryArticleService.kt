package me.rgunny.kachi.ai.application.service.article

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.exception.StoryArticleNotExcludableException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.article.ExcludeStoryArticleUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.model.ExcludeStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryMetricsPort
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.application.service.story.ExcludedArticleNotifier
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.ArticleExclusion
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 요약을 기다리는 기사를 관리자가 직접 요약에서 빼는 유스케이스.
 *
 * 뺀 기사는 알리지 않는다.
 */
@Service
class ExcludeStoryArticleService(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val storyArticleFinder: StoryArticleFinder,
    private val excludedArticleNotifier: ExcludedArticleNotifier,
    private val metrics: StorySummaryMetricsPort,
    private val schedule: SummarySchedulePolicy,
    private val clock: Clock
) : ExcludeStoryArticleUseCase {

    override suspend fun exclude(command: ExcludeStoryArticleCommand): StoryArticleSnapshot {
        var article = storyArticleFinder.findArticle(command.newsId)
        repeat(MAX_CAS_ATTEMPTS) {
            val now = Instant.now(clock)

            // 1. 요약을 기다리는 기사인지 확인한다.
            val story = storyArticleFinder.storyOf(article)
            if (!story.isPending(article)) {
                throw StoryArticleNotExcludableException(command.newsId, article.status)
            }
            // 기사와 story를 읽는 사이 병합이 기사를 옮긴 경우
            if (story.merged) {
                article = storyArticleFinder.findArticle(command.newsId)
                return@repeat
            }

            // 2. 기사를 빼고 남은 미요약을 story에 반영해 함께 쓴다. 경합에서 지면 다시 읽는다.
            val excluded = article.exclude(ArticleExclusion.manual(now))
            val changes = changesOf(story, article, excluded, now)
            if (aiStoryPersistencePort.saveChanges(changes)) {
                metrics.recordExclusion(ArticleExclusionReason.MANUAL)
                if (story.drafted && changes.stories.none { it.story.drafted }) {
                    metrics.recordDiscardedDraft(DraftDiscardReason.ARTICLE_EXCLUDED)
                }
                log.info(
                    "Story article excluded by operator: newsId={}, storyId={}, seq={}",
                    excluded.newsId,
                    excluded.storyId.value,
                    excluded.seq
                )

                return StoryArticleSnapshot.from(excluded)
            }
            article = storyArticleFinder.findArticle(command.newsId)
        }

        throw StoryRecordConflictException(storyId = article.storyId, attempts = MAX_CAS_ATTEMPTS)
    }

    /**
     * 기사와 story의 전이에, 알릴 다음 라운드가 없어진 자동 제외 기사의 이벤트를 더하는 함수.
     */
    private suspend fun changesOf(
        story: AiStory,
        article: AiStoryArticle,
        excluded: AiStoryArticle,
        now: Instant
    ): StoryArticleChanges {
        val remaining = aiStoryArticlePersistencePort.measurePending(
            storyId = story.storyId,
            afterSeq = story.summarizedThroughSeq,
            excluding = listOf(article.newsId)
        )
        val left = story.excludeManually(excluding = article, remaining = remaining, schedule = schedule, now = now)
        val saved = if (left.exclusionsDue) left.clearExclusions() else left
        val notice = if (left.exclusionsDue) {
            excludedArticleNotifier.noticeOf(saved, left.unnotifiedExclusions, now)
        } else {
            null
        }

        return StoryArticleChanges(
            stories = listOf(StoryChange(story = saved, expectedVersion = story.version)),
            articles = listOf(StoryArticleChange(before = article, after = excluded)),
            outboxes = listOfNotNull(notice)
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(ExcludeStoryArticleService::class.java)

        /** CAS 경합 재시도 상한. */
        const val MAX_CAS_ATTEMPTS = 3
    }
}
