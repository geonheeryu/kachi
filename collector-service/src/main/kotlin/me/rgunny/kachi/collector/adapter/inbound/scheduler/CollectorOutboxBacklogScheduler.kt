package me.rgunny.kachi.collector.adapter.inbound.scheduler

import jakarta.annotation.PostConstruct
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.adapter.monitoring.OutboxBacklogMetrics
import me.rgunny.kachi.collector.application.port.inbound.outbox.MeasureCollectorOutboxBacklogUseCase
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 설정된 주기마다 outbox 발행 대기를 측정해 gauge recorder에 넘기는 scheduler.
 *
 * 인스턴스마다 자기 지표를 내므로 실행 lock을 쓰지 않는다.
 */
@Component
class CollectorOutboxBacklogScheduler(
    private val measureOutboxBacklogUseCase: MeasureCollectorOutboxBacklogUseCase,
    private val metrics: OutboxBacklogMetrics,
    private val settings: CollectorOutboxBacklogSchedulerSettings
) {
    @PostConstruct
    fun logSchedulerSettings() {
        log.info(
            "Collector outbox backlog scheduler configured: initialDelay={}, fixedDelay={}",
            settings.initialDelay,
            settings.fixedDelay
        )
    }

    @Scheduled(
        fixedDelayString = CollectorOutboxBacklogSchedulerSettings.FIXED_DELAY_EXPRESSION,
        initialDelayString = CollectorOutboxBacklogSchedulerSettings.INITIAL_DELAY_EXPRESSION
    )
    suspend fun measure() {
        val backlog = try {
            measureOutboxBacklogUseCase.measure()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            log.warn("Outbox backlog measurement failed and the last measured values stay", error)
            return
        }

        metrics.record(backlog)
    }

    private companion object {
        val log = LoggerFactory.getLogger(CollectorOutboxBacklogScheduler::class.java)
    }
}
