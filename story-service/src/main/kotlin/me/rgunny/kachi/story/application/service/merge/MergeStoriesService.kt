package me.rgunny.kachi.story.application.service.merge

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.story.application.exception.StoryOperationErrorCode
import me.rgunny.kachi.story.application.exception.StoryOperationException
import me.rgunny.kachi.story.application.port.inbound.merge.MergeOpenStoriesUseCase
import me.rgunny.kachi.story.application.port.inbound.merge.MergeStoryPairUseCase
import me.rgunny.kachi.story.application.port.inbound.merge.model.MergeOpenStoriesResult
import me.rgunny.kachi.story.application.port.inbound.merge.model.MergeStoryPairCommand
import me.rgunny.kachi.story.application.port.inbound.merge.model.MergeStoryPairResult
import me.rgunny.kachi.story.application.port.outbound.candidateindex.CandidateIndexPort
import me.rgunny.kachi.story.application.port.outbound.candidateindex.model.CandidateQuery
import me.rgunny.kachi.story.application.port.outbound.outbox.StoryOutboxEventSerializer
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StoryMergedEvent
import me.rgunny.kachi.story.application.port.outbound.outbox.model.toOutbox
import me.rgunny.kachi.story.application.port.outbound.story.StoryPersistencePort
import me.rgunny.kachi.story.application.port.outbound.story.StoryReorganizePersistencePort
import me.rgunny.kachi.story.application.port.outbound.story.model.ReorganizeOutcome
import me.rgunny.kachi.story.application.service.assembly.AssemblyPolicy
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryId
import me.rgunny.kachi.story.domain.StoryStatus
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * OPEN story 쌍을 합치는 유스케이스.
 */
@Service
class MergeStoriesService(
    private val storyPersistencePort: StoryPersistencePort,
    private val candidateIndexPort: CandidateIndexPort,
    private val reorganizePersistencePort: StoryReorganizePersistencePort,
    private val eventSerializer: StoryOutboxEventSerializer,
    private val mergePolicy: StoryMergePolicy,
    private val assemblyPolicy: AssemblyPolicy,
    private val clock: Clock
) : MergeOpenStoriesUseCase, MergeStoryPairUseCase {

    override suspend fun mergeOpenStories(): MergeOpenStoriesResult {
        val now = Instant.now(clock)
        val scanned = storyPersistencePort.find(
            status = StoryStatus.OPEN,
            openedAfter = now.minus(mergePolicy.scanWindow),
            limit = mergePolicy.scanLimit
        )

        // 이번 틱의 병합까지 반영한 story의 최신 상태(스캔 목록은 틱 시작 시점의 스냅샷)
        val current = scanned.associateBy { it.id }.toMutableMap()
        val absorbed = mutableSetOf<StoryId>()

        // 금지 상대의 `mergedInto`를 따라가며 이번 틱에 저장소에서 읽은 story(저장소에 없으면 null)
        val mergeTrail = mutableMapOf<StoryId, Story?>()

        // 이번 틱에서 이미 시도한 쌍(경합으로 건너뛴 쌍도 다시 시도하지 않음)
        val attempted = mutableSetOf<Set<StoryId>>()
        var mergedCount = 0
        var conflictedCount = 0
        var indexReassignFailureCount = 0

        for (subjectId in scanned.map { it.id }) {
            if (subjectId in absorbed) {
                continue
            }

            for (partner in partnersOf(current.getValue(subjectId), absorbed, current, mergeTrail, now)) {
                val subject = current.getValue(subjectId)
                if (partner.id in absorbed || subject.articleCount + partner.articleCount > assemblyPolicy.maxArticles) {
                    continue
                }
                // 이번 틱의 앞선 병합까지 반영한 평균
                if (subject.centroid.meanPairCosine(partner.centroid) < assemblyPolicy.thetaHigh) {
                    continue
                }
                // 이번 틱의 앞선 병합으로 물려받은 금지 쌍
                if (subject.mergeBlockedWith(partner, survivorIdsOf(listOf(subject, partner), current, mergeTrail))) {
                    continue
                }
                if (!attempted.add(setOf(subject.id, partner.id))) {
                    continue
                }

                val (survivor, source) = survivorOf(subject, partner)
                val survivorAfter = survivor.absorb(source, now)
                val sourceAfter = source.mergeInto(survivor, now)

                val outcome = reorganizePersistencePort.merge(
                    target = survivorAfter,
                    source = sourceAfter,
                    expectedTargetVersion = survivor.version,
                    expectedSourceVersion = source.version,
                    outbox = outboxOf(sourceAfter, survivorAfter, now)
                )
                if (outcome == ReorganizeOutcome.STORY_CHANGED) {
                    conflictedCount += 1
                    continue
                }

                mergedCount += 1
                absorbed += source.id
                current[survivorAfter.id] = survivorAfter
                current[sourceAfter.id] = sourceAfter
                if (!reassignIndex(source.id, survivorAfter.id)) {
                    indexReassignFailureCount += 1
                }
                logMerged(survivorAfter, sourceAfter)
                if (source.id == subjectId) {
                    break
                }
            }
        }

        return MergeOpenStoriesResult(
            scannedCount = scanned.size,
            mergedCount = mergedCount,
            conflictedCount = conflictedCount,
            indexReassignFailureCount = indexReassignFailureCount
        )
    }

    override suspend fun mergeStoryPair(command: MergeStoryPairCommand): MergeStoryPairResult {
        val now = Instant.now(clock)
        val (target, source) = pairOf(command)
        val survivorAfter = target.absorbByOperator(source, now)
        val sourceAfter = source.mergeInto(target, now)

        val outcome = reorganizePersistencePort.merge(
            target = survivorAfter,
            source = sourceAfter,
            expectedTargetVersion = target.version,
            expectedSourceVersion = source.version,
            outbox = outboxOf(sourceAfter, survivorAfter, now)
        )
        if (outcome == ReorganizeOutcome.STORY_CHANGED) {
            throw StoryOperationException(
                errorCode = StoryOperationErrorCode.REORGANIZE_CONFLICT,
                detail = "storyId=${target.id.value}, mergedStoryId=${source.id.value}"
            )
        }

        reassignIndex(source.id, survivorAfter.id)
        logMerged(survivorAfter, sourceAfter)

        return MergeStoryPairResult(survivor = survivorAfter, mergedStoryId = source.id)
    }

    private suspend fun partnersOf(
        subject: Story,
        absorbed: Set<StoryId>,
        current: Map<StoryId, Story>,
        mergeTrail: MutableMap<StoryId, Story?>,
        now: Instant
    ): List<Story> {
        val hits = candidateIndexPort.search(
            CandidateQuery(
                embedding = subject.centroid,
                collectedAfter = now.minus(assemblyPolicy.candidateWindow),
                limit = assemblyPolicy.candidateLimit
            )
        )
        val partnerIds = hits.map { it.storyId }.toSet() - subject.id - absorbed
        if (partnerIds.isEmpty()) {
            return emptyList()
        }

        val openPartners = storyPersistencePort.findByIds(partnerIds).filter { it.status == StoryStatus.OPEN }
        val survivorIds = survivorIdsOf(openPartners + subject, current, mergeTrail)

        return openPartners
            .filterNot { subject.mergeBlockedWith(it, survivorIds) }
            .filter { it.centroid.model == subject.centroid.model }
            .filter { subject.articleCount + it.articleCount <= assemblyPolicy.maxArticles }
            .map { it to subject.centroid.meanPairCosine(it.centroid) }
            .sortedByDescending { (_, closeness) -> closeness }
            .map { (partner, _) -> partner }
    }

    /**
     * [stories]의 금지 상대마다 `mergedInto`를 끝까지 따라간 story의 id를 찾는 함수.
     */
    private suspend fun survivorIdsOf(
        stories: Collection<Story>,
        current: Map<StoryId, Story>,
        mergeTrail: MutableMap<StoryId, Story?>
    ): Map<StoryId, StoryId> {
        val blockedIds = stories.flatMap { it.noMergeWith }.toSet()

        var unread = blockedIds - current.keys - mergeTrail.keys
        while (unread.isNotEmpty()) {
            val found = storyPersistencePort.findByIds(unread).associateBy { it.id }
            unread.forEach { mergeTrail[it] = found[it] }
            unread = found.values.mapNotNull { it.mergedInto }.toSet() - current.keys - mergeTrail.keys
        }

        return blockedIds.associateWith { mergeChainEndOf(it, current, mergeTrail) }
    }

    /**
     * [start]에서 `mergedInto`를 끝까지 따라간 story의 id를 구하는 함수(이어진 story를 읽지 못했거나 순환하면 거기서 멈춤).
     */
    private fun mergeChainEndOf(start: StoryId, current: Map<StoryId, Story>, mergeTrail: Map<StoryId, Story?>): StoryId {
        val visited = mutableSetOf(start)
        var end = start
        while (true) {
            val next = (current[end] ?: mergeTrail[end])?.mergedInto
            if (next == null || !visited.add(next)) {
                return end
            }
            end = next
        }
    }

    /**
     * 쌍에서 살아남을 쪽과 흡수될 쪽을 정하는 함수.
     */
    private fun survivorOf(a: Story, b: Story): Pair<Story, Story> {
        val survivorFirst = when {
            a.openedAt != b.openedAt -> a.openedAt.isBefore(b.openedAt)
            else -> a.id.value.toString() < b.id.value.toString()
        }

        return if (survivorFirst) a to b else b to a
    }

    /**
     * 운영자가 지정한 두 story를 읽어 합칠 수 있는지 확인하는 함수.
     */
    private suspend fun pairOf(command: MergeStoryPairCommand): Pair<Story, Story> {
        if (command.targetStoryId == command.sourceStoryId) {
            throw StoryOperationException(
                errorCode = StoryOperationErrorCode.MERGE_INCOMPATIBLE,
                detail = "같은 story입니다: ${command.targetStoryId.value}"
            )
        }
        val target = openStoryOf(command.targetStoryId)
        val source = openStoryOf(command.sourceStoryId)
        if (target.centroid.model != source.centroid.model) {
            throw StoryOperationException(
                errorCode = StoryOperationErrorCode.MERGE_INCOMPATIBLE,
                detail = "centroid 모델이 다릅니다: target=${target.centroid.model.code}, source=${source.centroid.model.code}"
            )
        }
        if (target.articleCount + source.articleCount > assemblyPolicy.maxArticles) {
            throw StoryOperationException(
                errorCode = StoryOperationErrorCode.MERGE_INCOMPATIBLE,
                detail = "합산 기사 수가 상한을 넘습니다: ${target.articleCount + source.articleCount} > ${assemblyPolicy.maxArticles}"
            )
        }

        return target to source
    }

    private suspend fun openStoryOf(storyId: StoryId): Story {
        val story = storyPersistencePort.findById(storyId)
            ?: throw StoryOperationException(StoryOperationErrorCode.STORY_NOT_FOUND, "storyId=${storyId.value}")
        if (story.status != StoryStatus.OPEN) {
            throw StoryOperationException(
                errorCode = StoryOperationErrorCode.STORY_NOT_OPEN,
                detail = "storyId=${storyId.value}, status=${story.status}"
            )
        }

        return story
    }

    private fun outboxOf(merged: Story, survivor: Story, now: Instant): StoryOutbox {
        val event = StoryMergedEvent.from(merged, survivor)

        return event.toOutbox(payload = eventSerializer.serialize(event), now = now)
    }

    private suspend fun reassignIndex(from: StoryId, to: StoryId): Boolean {
        return runCatching { candidateIndexPort.reassignStory(from, to) }
            .onFailure { error ->
                log.warn(
                    "Failed to reassign index entries of merged story: mergedId={}, survivorId={}",
                    from.value,
                    to.value,
                    error
                )
            }
            .isSuccess
    }

    private fun logMerged(survivor: Story, source: Story) {
        log.info(
            "Stories merged: survivorId={}, mergedId={}, articleCount={}",
            survivor.id.value,
            source.id.value,
            survivor.articleCount
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(MergeStoriesService::class.java)
    }
}
