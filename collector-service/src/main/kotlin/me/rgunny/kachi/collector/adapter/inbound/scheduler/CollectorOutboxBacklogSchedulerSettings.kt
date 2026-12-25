package me.rgunny.kachi.collector.adapter.inbound.scheduler

import java.time.Duration

/**
 * outbox 밀림 측정 scheduler가 보는 실행 설정.
 *
 * `kachi.collector.outbox.backlog`
 */
data class CollectorOutboxBacklogSchedulerSettings(
    val fixedDelay: Duration,
    val initialDelay: Duration
) {
    companion object {
        const val PREFIX = "kachi.collector.outbox.backlog"

        // @Scheduled 애노테이션 인자용 placeholder 식(상수 문자열만 허용)
        const val FIXED_DELAY_EXPRESSION = "\${$PREFIX.fixed-delay}"
        const val INITIAL_DELAY_EXPRESSION = "\${$PREFIX.initial-delay}"
    }
}
