package me.rgunny.kachi.ai.config

import java.time.Duration

/**
 * 일시 실패한 story 요약을 다시 시도하는 간격의 설정.
 */
data class SummaryWorkerRetryProperties(
    val baseDelay: Duration,
    val maxDelay: Duration
)
