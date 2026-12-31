package me.rgunny.kachi.collector.adapter.inbound.scheduler

import jakarta.annotation.PostConstruct
import me.rgunny.kachi.collector.adapter.inbound.outbox.CollectorOutboxRelayAlreadyRunning
import me.rgunny.kachi.collector.adapter.inbound.outbox.CollectorOutboxRelayExecutor
import me.rgunny.kachi.collector.adapter.inbound.outbox.CollectorOutboxRelayFinished
import me.rgunny.kachi.collector.adapter.inbound.outbox.CollectorOutboxRelayLockUnavailable
import me.rgunny.kachi.collector.adapter.inbound.outbox.CollectorOutboxRelaySettings
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 설정된 주기마다 outbox relay를 실행하는 scheduler.
 */
@Component
@ConditionalOnProperty(
    prefix = CollectorOutboxRelaySettings.PREFIX,
    name = ["enabled"],
    havingValue = "true"
)
class CollectorOutboxRelayScheduler(
    private val executor: CollectorOutboxRelayExecutor,
    private val settings: CollectorOutboxRelaySettings
) {
    @PostConstruct
    fun logSchedulerProperties() {
        log.info(
            "AI outbox relay scheduler configured: publisherId={}, initialDelay={}, fixedDelay={}, batchSize={}, visibilityTimeout={}",
            settings.publisherId,
            settings.initialDelay,
            settings.fixedDelay,
            settings.batchSize,
            settings.publishingVisibilityTimeout
        )
    }

    @Scheduled(
        fixedDelayString = CollectorOutboxRelaySettings.FIXED_DELAY_EXPRESSION,
        initialDelayString = CollectorOutboxRelaySettings.INITIAL_DELAY_EXPRESSION
    )
    suspend fun relay() {
        runCatching {
            executor.execute()
        }.onSuccess { result ->
            // 1. 이미 실행 중인 tick이 있으면 실패로 보지 않고 이번 tick만 건너뛴다.
            when (result) {
                is CollectorOutboxRelayAlreadyRunning ->
                    log.info(
                        "Skip scheduled outbox relay because another relay is running: startedAt={}",
                        result.runningRelay.startedAt
                    )

                // 2. lock을 확인할 수 없는 것은 건너뛴 것이 아니라 장애이므로 원인과 함께 남긴다.
                is CollectorOutboxRelayLockUnavailable ->
                    log.warn(
                        "Skip scheduled outbox relay because the execution lock could not be checked",
                        result.cause
                    )

                // 3. 다룰 행이 없는 tick이 대부분이므로 처리한 행이 있을 때만 집계를 남긴다.
                is CollectorOutboxRelayFinished ->
                    if (result.result.processed > 0) {
                        log.info(
                            "Scheduled outbox relay finished: processed={}, published={}, retried={}, dead={}, staleRecovered={}, completedAt={}",
                            result.result.processed,
                            result.result.published,
                            result.result.retried,
                            result.result.dead,
                            result.result.staleRecovered,
                            result.result.completedAt
                        )
                    }
            }
        }.onFailure { error ->
            // 4. scheduler 루프가 중단되지 않도록 예외는 로그로 남기고 삼킨다.
            log.warn("Scheduled outbox relay failed", error)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(CollectorOutboxRelayScheduler::class.java)
    }
}
