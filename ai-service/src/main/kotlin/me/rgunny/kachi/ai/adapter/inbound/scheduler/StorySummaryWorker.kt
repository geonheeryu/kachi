package me.rgunny.kachi.ai.adapter.inbound.scheduler

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.time.withTimeoutOrNull
import me.rgunny.kachi.ai.adapter.monitoring.StorySummaryMetrics
import me.rgunny.kachi.ai.application.port.inbound.summary.SummarizeDueStoryUseCase
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component

/**
 * 빈 자리마다 요약할 시각이 된 story를 이어서 맡는 워커.
 *
 * 유예 안에 끝나지 않은 요약은 취소하고, 그 story는 맡은 시한이 지난 뒤 다른 워커가 저장된 초안부터 잇는다.
 */
@Component
@ConditionalOnProperty(prefix = StorySummaryWorkerSettings.PREFIX, name = ["enabled"], havingValue = "true")
class StorySummaryWorker(
    private val summarizeDueStoryUseCase: SummarizeDueStoryUseCase,
    private val metrics: StorySummaryMetrics,
    private val settings: StorySummaryWorkerSettings
) : SmartLifecycle {

    private val slots = Semaphore(settings.concurrency)

    /** 이 기동에서 띄운 요약의 부모(멈춰 있으면 null). */
    @Volatile
    private var running: CompletableJob? = null

    @Volatile
    private var accepting = false

    override fun start() {
        running = SupervisorJob()
        accepting = true
        log.info(
            "Story summary worker started: concurrency={}, pollDelay={}, shutdownGrace={}",
            settings.concurrency,
            settings.pollDelay,
            settings.shutdownGrace
        )
    }

    override fun stop() {
        runBlocking { shutDown() }
    }

    override fun stop(callback: Runnable) {
        CoroutineScope(Dispatchers.Default).launch {
            try {
                shutDown()
            } finally {
                callback.run()
            }
        }
    }

    override fun isRunning(): Boolean = running != null

    /**
     * 빈 자리마다 요약을 시작하고 끝나기를 기다리지 않는 함수.
     */
    fun wake() {
        val parent = running ?: return
        repeat(settings.concurrency) {
            if (!accepting || !slots.tryAcquire()) {
                return
            }
            CoroutineScope(Dispatchers.Default + parent)
                .launch { drain() }
                .invokeOnCompletion { slots.release() }
        }
    }

    /**
     * 맡을 story가 없을 때까지 이어서 요약하는 함수.
     *
     * 일시 실패로 미룬 뒤에는 다음 story도 같은 까닭으로 실패하기 쉬워 다음 주기에 맡긴다.
     */
    private suspend fun drain() {
        while (accepting) {
            val result = try {
                summarizeDueStoryUseCase.summarizeNext()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                metrics.recordError()
                log.error("Story summary worker failed and will retry at the next poll", error)
                return
            } ?: return

            metrics.recordOutcome(result.outcome)
            if (result.outcome == StorySummaryOutcome.POSTPONED) {
                return
            }
        }
    }

    private suspend fun shutDown() {
        accepting = false
        val parent = running ?: return
        val unfinished = parent.children.toList()

        if (withTimeoutOrNull(settings.shutdownGrace) { unfinished.joinAll() } == null) {
            log.warn("Story summaries cancelled by shutdown: stories={}", unfinished.count(Job::isActive))
        }
        parent.cancel()
        running = null
    }

    private companion object {
        val log = LoggerFactory.getLogger(StorySummaryWorker::class.java)
    }
}
