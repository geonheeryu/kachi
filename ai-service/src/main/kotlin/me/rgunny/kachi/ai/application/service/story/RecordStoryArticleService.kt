package me.rgunny.kachi.ai.application.service.story

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.RecordStoryArticleUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.RecordStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.RecordStoryArticleResult
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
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
    private val schedule: SummarySchedulePolicy,
    private val clock: Clock
) : RecordStoryArticleUseCase {

    override suspend fun record(command: RecordStoryArticleCommand): RecordStoryArticleResult {
        repeat(MAX_CAS_ATTEMPTS) {
            val now = Instant.now(clock)

            // 1. 흡수 체인의 끝에서 기사가 속할 story를 찾고, 처음 보는 story면 연다.
            val tracked = resolveTarget(command.storyId)
            val story = tracked ?: AiStory.open(storyId = command.storyId, snapshot = command.snapshot, now = now)

            // 2. 기사에 다음 일련번호를 주고, 같은 제목이 이미 있으면 요약에서 뺀다.
            val article = articleOf(command, story)

            // 3. 기사와 story의 전이를 한 트랜잭션으로 쓴다. 경합에서 지면 다시 읽는다.
            val recorded = recordedStory(command, article, story, now)
            val outcome = if (tracked == null) {
                aiStoryArticlePersistencePort.openStory(story = recorded, article = article)
            } else {
                aiStoryArticlePersistencePort.attach(
                    article = article,
                    story = recorded,
                    expectedVersion = tracked.version
                )
            }
            val replayed = when (outcome) {
                RecordStoryArticleOutcome.RECORDED -> false
                RecordStoryArticleOutcome.DUPLICATED -> true
                RecordStoryArticleOutcome.STORY_CHANGED -> return@repeat
            }

            return RecordStoryArticleResult(storyId = story.storyId, replayed = replayed)
        }

        throw StoryRecordConflictException(storyId = command.storyId, attempts = MAX_CAS_ATTEMPTS)
    }

    private suspend fun resolveTarget(storyId: StoryId): AiStory? {
        var current = aiStoryPersistencePort.findByStoryId(storyId) ?: return null
        val visited = mutableSetOf(storyId)

        while (true) {
            val next = current.mergedInto ?: return current
            check(visited.add(next)) { "story 흡수 체인에 순환이 있습니다: ${next.value}" }
            current = checkNotNull(aiStoryPersistencePort.findByStoryId(next)) {
                "흡수 체인의 story 상태가 없습니다: ${next.value}"
            }
        }
    }

    private suspend fun articleOf(command: RecordStoryArticleCommand, story: AiStory): AiStoryArticle {
        val article = AiStoryArticle.create(
            newsId = command.newsId,
            storyId = story.storyId,
            seq = story.nextSeq,
            source = command.source,
            title = command.title,
            excerpt = command.excerpt,
            url = command.url,
            publishedAt = command.publishedAt,
            collectedAt = command.collectedAt,
            attachedAt = command.attachedAt
        )
        val titleRepeated = !story.addsKeyword(command.snapshot.keywords) &&
            aiStoryArticlePersistencePort.existsTitle(story.storyId, article.titleKey)

        return if (titleRepeated) article.markRepeated() else article
    }

    /**
     * 기사를 받은 뒤의 story 상태를 만드는 함수.
     *
     * 흡수된 story로 온 기사의 스냅샷은 닫힌 story의 상태라 반영하지 않는다.
     */
    private fun recordedStory(
        command: RecordStoryArticleCommand,
        article: AiStoryArticle,
        story: AiStory,
        now: Instant
    ): AiStory {
        val snapshot = command.snapshot.takeIf { story.storyId == command.storyId }

        return when (article.status) {
            AiStoryArticleStatus.ACTIVE -> story.accept(
                snapshot = snapshot,
                attachedAt = command.attachedAt,
                schedule = schedule,
                now = now
            )
            AiStoryArticleStatus.REPEATED -> story.acceptRepeated(
                keywords = command.snapshot.keywords,
                snapshot = snapshot,
                now = now
            )
            AiStoryArticleStatus.EXCLUDED -> error("새로 붙은 기사는 제외될 수 없습니다: ${article.newsId}")
        }
    }

    private companion object {
        /** CAS 경합 재시도 상한. */
        const val MAX_CAS_ATTEMPTS = 3
    }
}
