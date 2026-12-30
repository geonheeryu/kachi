package me.rgunny.kachi.ai.domain.story

import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * 기사 한 건의 분리 요청과 분리의 기록.
 *
 * @property requestId 응답을 기다리는 분리 요청(기다리지 않으면 null)
 * @property requestedAt 응답을 기다리는 분리 요청의 시각(기다리지 않으면 null)
 * @property rejected 거절되어 다시 분리를 요청하지 않을 기사인지
 * @property mismatches story의 소속이 어긋나 거절된 횟수
 * @property splitAt 이 기사를 옮긴 마지막 분리의 시각(옮긴 적이 없으면 null). 저장 정밀도인 밀리초까지다
 */
data class ArticleSplit(
    val requestId: String?,
    val requestedAt: Instant?,
    val rejected: Boolean,
    val mismatches: Int,
    val splitAt: Instant?
) {
    init {
        require((requestId == null) == (requestedAt == null)) { "분리 요청과 요청 시각이 맞지 않습니다: $requestId" }
        require(mismatches >= 0) { "거절 횟수는 0 이상이어야 합니다: $mismatches" }
    }

    /** 분리 요청의 응답을 기다리는지. */
    val awaiting: Boolean
        get() = requestId != null

    /**
     * 분리 요청 [requestId]의 응답을 기다리는 기록을 만드는 함수.
     */
    fun request(requestId: String, now: Instant): ArticleSplit {
        require(!rejected) { "분리가 거절된 기사는 다시 분리를 요청할 수 없습니다: $requestId" }

        return copy(requestId = requestId, requestedAt = now)
    }

    /**
     * 기다리던 요청이 거절된 기록을 만드는 함수.
     *
     * 소속이 어긋난 거절은 두 번째부터 다시 요청하지 않을 기사로 본다.
     */
    fun reject(reason: SplitRejectionReason): ArticleSplit {
        val counted = if (reason.conclusive) mismatches else mismatches + 1

        return copy(
            requestId = null,
            requestedAt = null,
            rejected = reason.conclusive || counted >= MAX_MISMATCHES,
            mismatches = counted
        )
    }

    /**
     * [splitAt]의 분리가 이 기사를 이미 옮겼거나 그보다 뒤의 분리가 옮겼는지 판정하는 함수.
     */
    fun supersedes(splitAt: Instant): Boolean {
        return this.splitAt != null && this.splitAt >= splitAt.truncatedTo(ChronoUnit.MILLIS)
    }

    companion object {
        private const val MAX_MISMATCHES = 2

        /** 분리를 요청한 적도 옮긴 적도 없는 기록. */
        val NONE = ArticleSplit(requestId = null, requestedAt = null, rejected = false, mismatches = 0, splitAt = null)

        /**
         * [splitAt]의 분리로 다른 story에 옮긴 기록을 만드는 함수.
         *
         * 앞 story에서 받은 거절은 옮긴 story에 이어지지 않는다.
         */
        fun moved(splitAt: Instant): ArticleSplit = NONE.copy(splitAt = splitAt.truncatedTo(ChronoUnit.MILLIS))
    }
}
