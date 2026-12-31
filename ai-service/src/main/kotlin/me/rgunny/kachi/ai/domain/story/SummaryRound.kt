package me.rgunny.kachi.ai.domain.story

import java.time.Instant
import me.rgunny.kachi.ai.domain.llm.TokenUsage
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind

/**
 * 미요약 기사를 묶음으로 나눠 요약 버전 하나를 만드는 작업의 진행 상태.
 *
 * 범위는 여는 시점에 정해져 그 뒤에 붙은 기사는 다음 라운드가 싣는다.
 *
 * @property cutSeq 이 라운드가 다루는 마지막 기사 일련번호
 * @property cursorSeq 읽기를 마친 마지막 기사 일련번호
 * @property stepSize 다음 묶음에 넣을 기사 수의 상한
 * @property draft 반영한 묶음까지의 요약(반영한 묶음이 없으면 null)
 * @property coveredCount 초안에 반영한 기사 수
 * @property developed 반영한 묶음 가운데 새 전개로 판정된 것이 있는지
 * @property earliestCollectedAt 초안에 반영한 기사의 가장 이른 수집 시각(반영한 묶음이 없으면 null)
 * @property tokenUsage 초안에 반영한 호출들이 쓴 token의 합
 */
data class SummaryRound(
    val openedAt: Instant,
    val cutSeq: Long,
    val cursorSeq: Long,
    val stepSize: Int,
    val draft: SummaryDraft?,
    val coveredCount: Int,
    val developed: Boolean,
    val earliestCollectedAt: Instant?,
    val tokenUsage: TokenUsage
) {
    init {
        require(stepSize >= 1) { "묶음의 기사 수 상한은 1 이상이어야 합니다: $stepSize" }
        require(cursorSeq <= cutSeq) { "읽은 자리가 라운드의 끝을 넘습니다: cursor=$cursorSeq, cut=$cutSeq" }
        require((draft == null) == (coveredCount == 0)) { "초안과 반영한 기사 수가 맞지 않습니다: covered=$coveredCount" }
        require((draft == null) == (earliestCollectedAt == null)) { "초안과 가장 이른 수집 시각이 맞지 않습니다" }
    }

    /** 범위의 기사를 모두 읽었는지. */
    val finished: Boolean
        get() = cursorSeq == cutSeq

    /** 반영한 묶음 전체로 본 전개 종류. */
    val kind: StoryDevelopmentKind
        get() = if (developed) StoryDevelopmentKind.DEVELOPMENT else StoryDevelopmentKind.NO_CHANGE

    /**
     * 묶음 하나를 반영하고 읽은 자리를 그 묶음의 끝으로 옮긴 라운드를 만드는 함수.
     */
    fun apply(step: SummaryStep): SummaryRound {
        require(step.afterSeq == cursorSeq) {
            "묶음이 시작한 자리가 읽은 자리와 다릅니다: after=${step.afterSeq}, cursor=$cursorSeq"
        }
        require(step.throughSeq in cursorSeq + 1..cutSeq) {
            "묶음이 라운드의 남은 범위를 벗어납니다: through=${step.throughSeq}, cursor=$cursorSeq, cut=$cutSeq"
        }
        require(step.articleCount <= minOf(stepSize.toLong(), step.throughSeq - cursorSeq)) {
            "묶음의 기사가 상한이나 범위보다 많습니다: articles=${step.articleCount}, stepSize=$stepSize"
        }

        return copy(
            cursorSeq = step.throughSeq,
            draft = step.draft,
            coveredCount = coveredCount + step.articleCount,
            developed = developed || step.kind == StoryDevelopmentKind.DEVELOPMENT,
            earliestCollectedAt = earliestCollectedAt?.let { minOf(it, step.earliestCollectedAt) } ?: step.earliestCollectedAt,
            tokenUsage = tokenUsage + step.tokenUsage
        )
    }

    /**
     * 범위에 더 읽을 기사가 없을 때 초안을 그대로 두고 읽은 자리를 끝으로 옮긴 라운드를 만드는 함수.
     *
     * 끝까지 실을 기사가 남아 있지 않다는 것은 부르는 쪽이 저장된 기사에서 확인한다.
     */
    fun finish(): SummaryRound = copy(cursorSeq = cutSeq)

    companion object {

        /**
         * [afterSeq] 뒤부터 [cutSeq]까지를 다루는 라운드를 여는 함수.
         */
        fun open(afterSeq: Long, cutSeq: Long, stepSize: Int, now: Instant): SummaryRound {
            return SummaryRound(
                openedAt = now,
                cutSeq = cutSeq,
                cursorSeq = afterSeq,
                stepSize = stepSize,
                draft = null,
                coveredCount = 0,
                developed = false,
                earliestCollectedAt = null,
                tokenUsage = TokenUsage.NONE
            )
        }
    }
}
