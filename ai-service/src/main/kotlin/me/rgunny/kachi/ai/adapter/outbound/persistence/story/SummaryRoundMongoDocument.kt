package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import me.rgunny.kachi.ai.domain.llm.TokenUsage
import me.rgunny.kachi.ai.domain.story.SummaryRound

/**
 * story document 안에 두는 요약 라운드.
 */
data class SummaryRoundMongoDocument(
    val openedAt: Instant,
    val cutSeq: Long,
    val cursorSeq: Long,
    val stepSize: Int,
    val draft: SummaryDraftMongoDocument?,
    val coveredCount: Int,
    val developed: Boolean,
    val earliestCollectedAt: Instant?,
    val inputTokens: Int,
    val outputTokens: Int
) {

    fun toDomain(): SummaryRound {
        return SummaryRound(
            openedAt = openedAt,
            cutSeq = cutSeq,
            cursorSeq = cursorSeq,
            stepSize = stepSize,
            draft = draft?.toDomain(),
            coveredCount = coveredCount,
            developed = developed,
            earliestCollectedAt = earliestCollectedAt,
            tokenUsage = TokenUsage(inputTokens = inputTokens, outputTokens = outputTokens)
        )
    }

    companion object {
        fun fromDomain(round: SummaryRound): SummaryRoundMongoDocument {
            return SummaryRoundMongoDocument(
                openedAt = round.openedAt,
                cutSeq = round.cutSeq,
                cursorSeq = round.cursorSeq,
                stepSize = round.stepSize,
                draft = round.draft?.let(SummaryDraftMongoDocument::fromDomain),
                coveredCount = round.coveredCount,
                developed = round.developed,
                earliestCollectedAt = round.earliestCollectedAt,
                inputTokens = round.tokenUsage.inputTokens,
                outputTokens = round.tokenUsage.outputTokens
            )
        }
    }
}
