package me.rgunny.kachi.notification.service.adapter.inbound.scheduler

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.inbound.outbox.MeasureNotificationOutboxBacklogUseCase
import me.rgunny.kachi.notification.service.adapter.monitoring.OutboxBacklogMetrics
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 설정된 주기마다 outbox 발행 대기를 측정해 gauge recorder에 넘기는 scheduler.
 *
 * 인스턴스마다 자기 지표를 내므로 실행 lock을 쓰지 않는다.
 */
@Component
class NotificationOutboxBacklogScheduler(
    private val measureOutboxBacklogUseCase: MeasureNotificationOutboxBacklogUseCase,
    private val metrics: OutboxBacklogMetrics,
) {

    @Scheduled(
        fixedDelayString = "\${kachi.notification.outbox.backlog.fixed-delay}",
        initialDelayString = "\${kachi.notification.outbox.backlog.initial-delay}",
    )
    fun measure() = runBlocking {
        val backlog = try {
            measureOutboxBacklogUseCase.measure()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            log.warn("notification outbox backlog measurement failed. the last measured values stay", exception)
            return@runBlocking
        }

        metrics.record(backlog)
    }

    private companion object {
        val log = LoggerFactory.getLogger(NotificationOutboxBacklogScheduler::class.java)
    }
}
