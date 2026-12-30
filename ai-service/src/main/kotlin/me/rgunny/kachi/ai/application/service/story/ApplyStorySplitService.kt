package me.rgunny.kachi.ai.application.service.story

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.exception.StoryArticleNotRecordedException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.story.ApplyStorySplitUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStorySplitCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStorySplitResult
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryMetricsPort
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StorySnapshot
import me.rgunny.kachi.ai.domain.story.SummarySchedulePolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * story 분리 이벤트를 받아 알리지 않은 기사를 새 story로 옮기고 두 story의 분리 뒤 상태를 반영하는 유스케이스.
 */
@Service
class ApplyStorySplitService(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val mergedStoryResolver: MergedStoryResolver,
    private val excludedArticleNotifier: ExcludedArticleNotifier,
    private val metrics: StorySummaryMetricsPort,
    private val schedule: SummarySchedulePolicy,
    private val clock: Clock
) : ApplyStorySplitUseCase {

    override suspend fun apply(command: ApplyStorySplitCommand): ApplyStorySplitResult {
        repeat(MAX_CAS_ATTEMPTS) {
            val now = Instant.now(clock)

            // 1. 분리한 기사의 사본과 그 기사가 놓인 story를 읽는다. 사본이 없는 기사가 있으면 재전달에 맡긴다.
            val articles = findArticles(command)
            val located = articles.map { it.storyId }.distinct().associateWith { findStory(it) }

            // 2. 흡수 체인의 끝에서 기사가 도착할 story를 찾고, 처음 보는 story면 연다.
            val tracked = mergedStoryResolver.resolve(command.newStoryId)
            val target = tracked ?: AiStory.open(storyId = command.newStoryId, snapshot = command.newSnapshot, now = now)

            // 3. 옮길 기사에 도착 story의 일련번호를 준다.
            val moves = articles
                .filter { !it.split.supersedes(command.splitAt) && isMovable(it, located.getValue(it.storyId), target) }
                .sortedWith(compareBy({ it.storyId.value }, { it.seq }))
                .mapIndexed { index, article ->
                    StoryArticleChange(
                        before = article,
                        after = article.moveBySplit(target.storyId, target.nextSeq + index, command.splitAt)
                    )
                }

            // 4. 떠나는 story와 도착한 story의 전이를 기사와 함께 쓴다. 경합에서 지면 다시 읽는다.
            val origin = located[command.storyId] ?: aiStoryPersistencePort.findByStoryId(command.storyId)
            val changes = leavingChanges(command, moves, located, origin, target, now) +
                listOfNotNull(
                    if (origin == null) openedOrigin(command, now) else null,
                    arrivingChange(command, moves, located, target, tracked, now)
                )
            if (changes.isNotEmpty() && !save(changes, moves, now)) {
                return@repeat
            }
            repeat(changes.count { located[it.story.storyId]?.drafted == true && !it.story.drafted }) {
                metrics.recordDiscardedDraft(DraftDiscardReason.ARTICLE_MOVED)
            }
            log.info(
                "Story split applied: storyId={}, newStoryId={}, arrivedStoryId={}, requested={}, moved={}",
                command.storyId.value,
                command.newStoryId.value,
                target.storyId.value,
                command.newsIds.size,
                moves.size
            )

            return ApplyStorySplitResult(
                storyId = target.storyId,
                movedCount = moves.size,
                answeredRequestCount = moves.mapNotNull { it.before.split.requestId }.distinct().size
            )
        }

        throw StoryRecordConflictException(storyId = command.storyId, attempts = MAX_CAS_ATTEMPTS)
    }

    private suspend fun findArticles(command: ApplyStorySplitCommand): List<AiStoryArticle> {
        val articles = aiStoryArticlePersistencePort.findByNewsIds(command.newsIds)
        val missing = command.newsIds - articles.map { it.newsId }.toSet()
        if (missing.isNotEmpty()) {
            throw StoryArticleNotRecordedException(storyId = command.storyId, newsIds = missing)
        }

        return articles
    }

    private suspend fun findStory(storyId: StoryId): AiStory {
        return checkNotNull(aiStoryPersistencePort.findByStoryId(storyId)) { "기사가 놓인 story 상태가 없습니다: ${storyId.value}" }
    }

    /**
     * 기사를 도착 story의 미요약 기사로 옮길지 정하는 함수.
     *
     * 워터마크 아래의 기사는 놓인 story의 알림으로 이미 나갔다.
     * 분리 응답을 기다리는 기사는 어느 알림에도 실리지 않았으므로 도착 story가 놓인 story여도 새 일련번호를 받는다.
     */
    private fun isMovable(article: AiStoryArticle, story: AiStory, target: AiStory): Boolean {
        return when (article.status) {
            AiStoryArticleStatus.SPLIT_PENDING -> true
            AiStoryArticleStatus.REPEATED -> false
            AiStoryArticleStatus.ACTIVE,
            AiStoryArticleStatus.EXCLUDED -> article.storyId != target.storyId && article.seq > story.summarizedThroughSeq
        }
    }

    /**
     * 기사가 떠난 story와, 옮긴 기사가 없어도 분리 뒤 상태를 반영할 원 story의 전이를 만드는 함수.
     */
    private suspend fun leavingChanges(
        command: ApplyStorySplitCommand,
        moves: List<StoryArticleChange>,
        located: Map<StoryId, AiStory>,
        origin: AiStory?,
        target: AiStory,
        now: Instant
    ): List<StoryChange> {
        val leaving = moves.map { it.before }.groupBy { it.storyId }
        val outdated = origin?.takeIf { !it.merged && it.isNewer(command.snapshot) }

        return (leaving.keys.map(located::getValue) + listOfNotNull(outdated))
            .distinctBy { it.storyId }
            .filter { it.storyId != target.storyId }
            .map { story ->
                val articles = leaving[story.storyId].orEmpty()
                val remaining = aiStoryArticlePersistencePort.measurePending(
                    storyId = story.storyId,
                    afterSeq = story.summarizedThroughSeq,
                    excluding = articles.map { it.newsId }
                )
                val left = story.moveOut(
                    leaving = articles,
                    remaining = remaining,
                    snapshot = snapshotOf(command, story.storyId),
                    schedule = schedule,
                    now = now
                )

                StoryChange(story = left, expectedVersion = story.version)
            }
    }

    /**
     * 처음 보는 원 story를 분리 뒤의 상태로 여는 전이를 만드는 함수.
     *
     * 원 story를 만든 앞의 분리가 늦게 와도 그 분리의 스냅샷이 떠난 키워드를 되살리지 못한다.
     */
    private fun openedOrigin(command: ApplyStorySplitCommand, now: Instant): StoryChange {
        return StoryChange(
            story = AiStory.open(storyId = command.storyId, snapshot = command.snapshot, now = now),
            expectedVersion = null
        )
    }

    /**
     * 기사가 도착한 story의 전이(옮긴 기사도 반영할 상태도 없으면 null)를 만드는 함수.
     */
    private fun arrivingChange(
        command: ApplyStorySplitCommand,
        moves: List<StoryArticleChange>,
        located: Map<StoryId, AiStory>,
        target: AiStory,
        tracked: AiStory?,
        now: Instant
    ): StoryChange? {
        val snapshot = snapshotOf(command, target.storyId)
        val outdated = tracked != null && snapshot != null && tracked.isNewer(snapshot)
        if (moves.isEmpty() && !outdated) {
            return null
        }
        val unnotified = moves.map { it.before }
            .filter { it.newsId in located.getValue(it.storyId).unnotifiedExclusions }
            .map { it.newsId }

        return StoryChange(
            story = target.moveIn(
                arriving = moves.map { it.after },
                unnotified = unnotified,
                snapshot = snapshot,
                schedule = schedule,
                now = now
            ),
            expectedVersion = tracked?.version
        )
    }

    /**
     * story마다 따로 매긴 버전의 스냅샷이라 그 story의 것(분리의 두 story가 아니면 null)만 고르는 함수.
     */
    private fun snapshotOf(command: ApplyStorySplitCommand, storyId: StoryId): StorySnapshot? {
        return when (storyId) {
            command.storyId -> command.snapshot
            command.newStoryId -> command.newSnapshot
            else -> null
        }
    }

    /**
     * 알릴 다음 라운드가 열리지 않는 제외 기사의 이벤트를 더해 저장하는 함수.
     */
    private suspend fun save(changes: List<StoryChange>, moves: List<StoryArticleChange>, now: Instant): Boolean {
        val notices = changes.filter { it.story.exclusionsDue }
            .mapNotNull { excludedArticleNotifier.noticeOf(it.story.clearExclusions(), it.story.unnotifiedExclusions, now) }

        return aiStoryPersistencePort.saveChanges(
            StoryArticleChanges(
                stories = changes.map { if (it.story.exclusionsDue) it.copy(story = it.story.clearExclusions()) else it },
                articles = moves,
                outboxes = notices
            )
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(ApplyStorySplitService::class.java)

        /** CAS 경합 재시도 상한. */
        const val MAX_CAS_ATTEMPTS = 3
    }
}
