package me.rgunny.kachi.story.adapter.inbound.merge

import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.story.adapter.monitoring.StoryMetrics
import me.rgunny.kachi.story.application.port.inbound.merge.MergeOpenStoriesUseCase
import me.rgunny.kachi.story.application.port.outbound.lock.ExecutionLockPort
import me.rgunny.kachi.story.application.port.outbound.lock.model.AlreadyHeldExecutionLockOutcome
import me.rgunny.kachi.story.application.port.outbound.lock.model.ExecutedExecutionLockOutcome
import me.rgunny.kachi.story.application.port.outbound.lock.model.StoryExecutionLock
import me.rgunny.kachi.story.application.port.outbound.lock.model.UnavailableExecutionLockOutcome
import org.springframework.stereotype.Component

/**
 * 병합 요청의 중복 실행을 막고 유스케이스를 호출하는 executor.
 *
 * lock의 결과를 이 진입점의 언어로 옮기고 실행의 결과를 지표로 기록한다.
 */
@Component
class StoryMergeExecutor(
    private val mergeOpenStoriesUseCase: MergeOpenStoriesUseCase,
    private val executionLock: ExecutionLockPort,
    private val metrics: StoryMetrics
) {
    suspend fun execute(): StoryMergeExecution {
        val outcome = try {
            executionLock.withLock(StoryExecutionLock.STORY_MERGE) {
                mergeOpenStoriesUseCase.mergeOpenStories()
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            metrics.recordMergeError()
            throw exception
        }

        return when (outcome) {
            is ExecutedExecutionLockOutcome -> {
                metrics.recordMerge(outcome.value)
                CompletedStoryMergeExecution(outcome.value)
            }

            is AlreadyHeldExecutionLockOutcome -> {
                metrics.recordMergeAlreadyRunning()
                AlreadyRunningStoryMergeExecution(outcome.holder)
            }

            is UnavailableExecutionLockOutcome -> {
                metrics.recordMergeLockUnavailable()
                UnavailableStoryMergeExecution(outcome.cause)
            }
        }
    }
}
