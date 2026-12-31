package me.rgunny.kachi.ai.application.service.summary

import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome

/**
 * 맡은 표시가 지워졌거나 다른 워커로 넘어가 더 진행하지 않는 결과.
 */
data class SummaryEnded(
    val outcome: StorySummaryOutcome
) : SummaryProgress
