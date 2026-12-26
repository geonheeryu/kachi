package me.rgunny.kachi.collector.adapter.inbound.collection

import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetrics
import me.rgunny.kachi.collector.application.port.inbound.collection.CollectNewsUseCase
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectNewsCommand
import me.rgunny.kachi.collector.application.port.outbound.lock.model.CollectorExecutionLock
import me.rgunny.kachi.collector.application.port.outbound.lock.model.ExecutionLockOutcome
import me.rgunny.kachi.collector.application.port.outbound.lock.ExecutionLockPort
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * scheduler와 internal API에서 들어온 뉴스 수집 요청을 받아 중복 실행을 막고 수집 유스케이스를 호출하는 executor.
 *
 * 무엇을 보호하는지는 [CollectorExecutionLock.NEWS_COLLECTION]이 말하고, 그 규칙을 무엇이 지키는지는 알지 않는다.
 */
@Component
class NewsCollectionExecutor(
    private val collectNewsUseCase: CollectNewsUseCase,
    private val executionLock: ExecutionLockPort,
    private val metrics: CollectorMetrics
) {
    suspend fun execute(command: CollectNewsCommand): NewsCollectionExecutionResult {
        val startedAt = System.nanoTime()

        // 1. lock을 얻은 요청만 수집 유스케이스를 실행한다. 해제는 포트가 보장한다.
        val outcome = try {
            executionLock.withLock(CollectorExecutionLock.NEWS_COLLECTION) {
                collectNewsUseCase.collect(command)
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            // 2. 유스케이스가 예외로 끝난 요청을 기록하고 같은 예외를 던진다.
            metrics.recordRunError(elapsed(startedAt))
            throw exception
        }

        // 3. lock의 결과를 기록하고 이 진입점의 언어로 옮긴다.
        return when (outcome) {
            is ExecutionLockOutcome.Executed -> {
                metrics.recordRunCompleted(outcome.value, elapsed(startedAt))
                NewsCollectionExecutionResult.Started(outcome.value)
            }

            is ExecutionLockOutcome.AlreadyHeld -> {
                metrics.recordRunAlreadyRunning(elapsed(startedAt))
                NewsCollectionExecutionResult.AlreadyRunning(
                    runningCollection = RunningNewsCollection(startedAt = outcome.holder.acquiredAt)
                )
            }

            is ExecutionLockOutcome.Unavailable -> {
                metrics.recordRunLockUnavailable(elapsed(startedAt))
                NewsCollectionExecutionResult.LockUnavailable(outcome.cause)
            }
        }
    }

    private fun elapsed(startedAt: Long): Duration {
        return Duration.ofNanos(System.nanoTime() - startedAt)
    }
}
