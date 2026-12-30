package me.rgunny.kachi.ai.domain.quarantine

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.llm.LlmAttempt
import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * story를 한 번 격리한 기록.
 *
 * 다시 격리하면 새 기록을 만든다.
 */
class StoryQuarantine private constructor(
    val id: StoryQuarantineId,
    val storyId: StoryId,
    val reason: StoryQuarantineReason,
    /** 격리를 일으킨 기사(기사 한 건으로 좁혀지지 않은 격리면 null). */
    val articleNewsId: UUID?,
    /** 격리를 일으킨 호출의 모델 후보별 시도(초안을 만들지 못한 실패거나 호출의 실패가 아니면 빈 목록). */
    val attempts: List<LlmAttempt>,
    /** 격리 전에 요약에서 제외했고 알리지 않은 기사. */
    val excludedNewsIds: List<UUID>,
    val status: StoryQuarantineStatus,
    val quarantinedAt: Instant,
    /** 격리가 끝난 시각(격리 중이면 null). */
    val closedAt: Instant?
) {
    init {
        require((status == StoryQuarantineStatus.QUARANTINED) == (closedAt == null)) {
            "격리 상태와 끝난 시각이 맞지 않습니다: ${storyId.value} ($status)"
        }
    }

    val isQuarantined: Boolean
        get() = status == StoryQuarantineStatus.QUARANTINED

    fun release(now: Instant): StoryQuarantine = close(StoryQuarantineStatus.RELEASED, now)

    /**
     * story가 다른 story에 흡수되어 닫힌 기록을 만드는 함수.
     */
    fun closeByMerge(now: Instant): StoryQuarantine = close(StoryQuarantineStatus.MERGED, now)

    private fun close(status: StoryQuarantineStatus, now: Instant): StoryQuarantine {
        check(isQuarantined) { "격리 중인 기록만 닫을 수 있습니다: ${storyId.value}" }

        return StoryQuarantine(
            id = id,
            storyId = storyId,
            reason = reason,
            articleNewsId = articleNewsId,
            attempts = attempts,
            excludedNewsIds = excludedNewsIds,
            status = status,
            quarantinedAt = quarantinedAt,
            closedAt = now
        )
    }

    companion object {

        /**
         * 기사 [articleNewsId]의 입력 탓 실패로 격리한 기록을 만드는 함수.
         */
        fun ofInputFailure(
            storyId: StoryId,
            articleNewsId: UUID,
            attempts: List<LlmAttempt>,
            excludedNewsIds: List<UUID>,
            quarantinedAt: Instant
        ): StoryQuarantine {
            return open(
                storyId = storyId,
                reason = StoryQuarantineReason.REPEATED_INPUT_FAILURE,
                articleNewsId = articleNewsId,
                attempts = attempts,
                excludedNewsIds = excludedNewsIds,
                quarantinedAt = quarantinedAt
            )
        }

        /**
         * 라운드의 기사 수가 거듭 어긋나 격리한 기록을 만드는 함수.
         */
        fun ofInconsistentRound(
            storyId: StoryId,
            excludedNewsIds: List<UUID>,
            quarantinedAt: Instant
        ): StoryQuarantine {
            return open(
                storyId = storyId,
                reason = StoryQuarantineReason.ROUND_INCONSISTENT,
                articleNewsId = null,
                attempts = emptyList(),
                excludedNewsIds = excludedNewsIds,
                quarantinedAt = quarantinedAt
            )
        }

        fun restore(
            id: StoryQuarantineId,
            storyId: StoryId,
            reason: StoryQuarantineReason,
            articleNewsId: UUID?,
            attempts: List<LlmAttempt>,
            excludedNewsIds: List<UUID>,
            status: StoryQuarantineStatus,
            quarantinedAt: Instant,
            closedAt: Instant?
        ): StoryQuarantine {
            return StoryQuarantine(
                id = id,
                storyId = storyId,
                reason = reason,
                articleNewsId = articleNewsId,
                attempts = attempts,
                excludedNewsIds = excludedNewsIds,
                status = status,
                quarantinedAt = quarantinedAt,
                closedAt = closedAt
            )
        }

        private fun open(
            storyId: StoryId,
            reason: StoryQuarantineReason,
            articleNewsId: UUID?,
            attempts: List<LlmAttempt>,
            excludedNewsIds: List<UUID>,
            quarantinedAt: Instant
        ): StoryQuarantine {
            return StoryQuarantine(
                id = StoryQuarantineId.newId(),
                storyId = storyId,
                reason = reason,
                articleNewsId = articleNewsId,
                attempts = attempts,
                excludedNewsIds = excludedNewsIds,
                status = StoryQuarantineStatus.QUARANTINED,
                quarantinedAt = quarantinedAt,
                closedAt = null
            )
        }
    }
}
