package me.rgunny.kachi.notification.service.adapter.inbound.scheduler

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.inbound.monitoring.MeasureNotificationBacklogUseCase
import me.rgunny.kachi.notification.service.adapter.monitoring.NotificationBacklogMetrics
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 설정된 주기마다 알림의 밀림을 측정해 gauge recorder에 넘기는 scheduler.
 *
 * 인스턴스마다 자기 지표를 내므로 실행 lock을 쓰지 않는다.
 */
@Component
class NotificationBacklogScheduler(
    private val measureBacklogUseCase: MeasureNotificationBacklogUseCase,
    private val metrics: NotificationBacklogMetrics,
) {

    @Scheduled(
        fixedDelayString = "\${kachi.notification.backlog.fixed-delay}",
        initialDelayString = "\${kachi.notification.backlog.initial-delay}",
    )
    fun measure() = runBlocking {
        val backlog = try {
            measureBacklogUseCase.measure()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            log.warn("notification backlog measurement failed. the last measured values stay", exception)
            return@runBlocking
        }

        metrics.record(backlog)
    }

    private companion object {
        val log = LoggerFactory.getLogger(NotificationBacklogScheduler::class.java)
    }
}
