package me.rgunny.kachi.ai.adapter.inbound.scheduler

import java.time.Duration

/**
 * story 요약 워커가 보는 실행 설정.
 *
 * `kachi.ai.story-summary.worker`
 *
 * @property concurrency 인스턴스 하나가 함께 요약하는 story 수의 상한
 * @property shutdownGrace 종료할 때 진행 중인 요약이 끝나기를 기다리는 시간
 */
data class StorySummaryWorkerSettings(
    val pollDelay: Duration,
    val initialDelay: Duration,
    val concurrency: Int,
    val shutdownGrace: Duration
) {
    companion object {
        const val PREFIX = "kachi.ai.story-summary.worker"

        // @Scheduled 애노테이션 인자용 placeholder 식(상수 문자열만 허용)
        const val POLL_DELAY_EXPRESSION = "\${$PREFIX.poll-delay}"
        const val INITIAL_DELAY_EXPRESSION = "\${$PREFIX.initial-delay}"
    }

    init {
        require(pollDelay.isPositive) { "worker.poll-delay는 0보다 커야 합니다: $pollDelay" }
        require(!initialDelay.isNegative) { "worker.initial-delay는 0 이상이어야 합니다: $initialDelay" }
        require(concurrency >= 1) { "worker.concurrency는 1 이상이어야 합니다: $concurrency" }
        require(!shutdownGrace.isNegative) { "worker.shutdown-grace는 0 이상이어야 합니다: $shutdownGrace" }
    }
}
