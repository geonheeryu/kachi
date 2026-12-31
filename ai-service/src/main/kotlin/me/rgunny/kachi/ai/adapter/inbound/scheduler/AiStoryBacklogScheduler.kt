package me.rgunny.kachi.ai.adapter.inbound.scheduler

import jakarta.annotation.PostConstruct
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.ai.adapter.monitoring.StoryBacklogMetrics
import me.rgunny.kachi.ai.application.port.inbound.backlog.MeasureStoryBacklogUseCase
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 설정된 주기마다 요약, 격리, 분리 응답, 제외 확인의 대기 현황을 측정해 gauge recorder에 넘기는 scheduler.
 *
 * 인스턴스마다 자기 지표를 내므로 실행 lock을 쓰지 않는다.
 */
@Component
class AiStoryBacklogScheduler(
    private val measureStoryBacklogUseCase: MeasureStoryBacklogUseCase,
    private val metrics: StoryBacklogMetrics,
    private val settings: AiStoryBacklogSchedulerSettings
) {
    @PostConstruct
    fun logSchedulerProperties() {
        log.info(
            "AI story backlog scheduler configured: initialDelay={}, fixedDelay={}",
            settings.initialDelay,
            settings.fixedDelay
        )
    }

    @Scheduled(
        fixedDelayString = AiStoryBacklogSchedulerSettings.FIXED_DELAY_EXPRESSION,
        initialDelayString = AiStoryBacklogSchedulerSettings.INITIAL_DELAY_EXPRESSION
    )
    suspend fun measure() {
        val backlog = try {
            measureStoryBacklogUseCase.measure()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            log.warn("Story backlog measurement failed and the last measured values stay", error)
            return
        }

        metrics.record(backlog)
    }

    private companion object {
        val log = LoggerFactory.getLogger(AiStoryBacklogScheduler::class.java)
    }
}
