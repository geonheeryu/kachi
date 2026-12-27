package me.rgunny.kachi.ai.adapter.inbound.keyword

import me.rgunny.kachi.ai.application.port.inbound.keyword.ExpandKeywordsUseCase
import me.rgunny.kachi.ai.application.port.inbound.keyword.model.ExpandKeywordsCommand
import me.rgunny.kachi.ai.application.port.outbound.lock.model.AiExecutionLock
import me.rgunny.kachi.ai.application.port.outbound.lock.model.ExecutionLockOutcome
import me.rgunny.kachi.ai.application.port.outbound.lock.ExecutionLockPort
import org.springframework.stereotype.Component

/**
 * scheduler와 운영 API의 키워드 확장 요청을 [AiExecutionLock.KEYWORD_EXPANSION]으로 하나씩만 실행하는 executor.
 */
@Component
class AiKeywordExpansionExecutor(
    private val expandKeywordsUseCase: ExpandKeywordsUseCase,
    private val executionLock: ExecutionLockPort
) {
    suspend fun execute(command: ExpandKeywordsCommand): AiKeywordExpansionExecutionResult {
        // 1. lock을 얻은 요청만 확장 유스케이스를 실행한다. 해제는 포트가 보장한다.
        val outcome = executionLock.withLock(AiExecutionLock.KEYWORD_EXPANSION) {
            expandKeywordsUseCase.expand(command)
        }

        // 2. lock의 결과를 이 진입점의 언어로 옮긴다.
        return when (outcome) {
            is ExecutionLockOutcome.Executed ->
                AiKeywordExpansionStarted(outcome.value)

            is ExecutionLockOutcome.AlreadyHeld ->
                AiKeywordExpansionAlreadyRunning(
                    runningExpansion = RunningAiKeywordExpansion(startedAt = outcome.holder.acquiredAt)
                )

            is ExecutionLockOutcome.Unavailable ->
                AiKeywordExpansionLockUnavailable(outcome.cause)
        }
    }
}
