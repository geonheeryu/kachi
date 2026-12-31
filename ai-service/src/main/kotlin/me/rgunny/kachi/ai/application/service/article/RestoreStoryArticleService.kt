package me.rgunny.kachi.ai.application.service.article

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.article.RestoreStoryArticleUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.model.RestoreStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryMetricsPort
import me.rgunny.kachi.ai.application.service.story.MergedStoryResolver
import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 요약에서 제외한 기사를 새 일련번호의 미요약 기사로 되돌리는 유스케이스.
 *
 * 앞 일련번호는 워터마크 아래라 그대로 되돌리면 어느 라운드도 읽지 않는다.
 */
@Service
class RestoreStoryArticleService(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val storyArticleFinder: StoryArticleFinder,
    private val mergedStoryResolver: MergedStoryResolver,
    private val metrics: StorySummaryMetricsPort,
    private val schedule: SummarySchedulePolicy,
    private val clock: Clock
) : RestoreStoryArticleUseCase {

    override suspend fun restore(command: RestoreStoryArticleCommand): StoryArticleSnapshot {
        var article = storyArticleFinder.findExcluded(command.newsId)
        repeat(MAX_CAS_ATTEMPTS) {
            val now = Instant.now(clock)

            // 1. 흡수 체인의 끝에서 기사를 받을 story를 찾는다.
            val story = checkNotNull(mergedStoryResolver.resolve(article.storyId)) {
                "기사가 놓인 story 상태가 없습니다: ${article.storyId.value}"
            }

            // 2. 새 일련번호를 주고 story의 전이와 함께 쓴다. 경합에서 지면 다시 읽는다.
            val restored = article.restoreTo(storyId = story.storyId, seq = story.nextSeq)
            val saved = aiStoryPersistencePort.saveChanges(
                StoryArticleChanges(
                    stories = listOf(
                        StoryChange(
                            story = story.restoreArticle(restored, schedule, now),
                            expectedVersion = story.version
                        )
                    ),
                    articles = listOf(StoryArticleChange(before = article, after = restored)),
                    outboxes = emptyList()
                )
            )
            if (saved) {
                metrics.recordRestoration()
                log.info(
                    "Story article restored: newsId={}, storyId={}, seq={}, reason={}, excludedAt={}",
                    restored.newsId,
                    restored.storyId.value,
                    restored.seq,
                    article.exclusion?.reason,
                    article.exclusion?.excludedAt
                )

                return StoryArticleSnapshot.from(restored)
            }
            article = storyArticleFinder.findExcluded(command.newsId)
        }

        throw StoryRecordConflictException(storyId = article.storyId, attempts = MAX_CAS_ATTEMPTS)
    }

    private companion object {
        val log = LoggerFactory.getLogger(RestoreStoryArticleService::class.java)

        /** CAS 경합 재시도 상한. */
        const val MAX_CAS_ATTEMPTS = 3
    }
}
