package me.rgunny.kachi.ai.adapter.inbound.scheduler

import me.rgunny.kachi.ai.adapter.inbound.summary.StorySummaryWorker
import me.rgunny.kachi.ai.adapter.inbound.summary.StorySummaryWorkerSettings
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 설정된 주기마다 story 요약 워커의 빈 자리를 깨우는 scheduler.
 *
 * 맡을 story를 claim으로 정하므로 실행 lock을 쓰지 않는다.
 */
@Component
@ConditionalOnProperty(prefix = StorySummaryWorkerSettings.PREFIX, name = ["enabled"], havingValue = "true")
class StorySummaryWorkerScheduler(
    private val worker: StorySummaryWorker
) {

    @Scheduled(
        fixedDelayString = StorySummaryWorkerSettings.POLL_DELAY_EXPRESSION,
        initialDelayString = StorySummaryWorkerSettings.INITIAL_DELAY_EXPRESSION
    )
    fun poll() {
        worker.wake()
    }
}
