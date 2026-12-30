package me.rgunny.kachi.ai.config

import java.time.Duration

/**
 * story 요약 워커의 설정.
 *
 * 값 검증은 이 값들로 만드는 [me.rgunny.kachi.ai.application.service.summary.SummaryWorkerPolicy]와
 * [me.rgunny.kachi.ai.adapter.inbound.scheduler.StorySummaryWorkerSettings]가 맡는다.
 *
 * @property enabled false면 워커와 scheduler를 만들지 않아 요약할 시각이 된 story가 쌓인다
 */
data class SummaryWorkerProperties(
    val enabled: Boolean,
    val pollDelay: Duration,
    val initialDelay: Duration,
    val concurrency: Int,
    val claimLease: Duration,
    val maxClaimDuration: Duration,
    val maxStepsPerClaim: Int,
    val shutdownGrace: Duration,
    val retry: SummaryWorkerRetryProperties
)
