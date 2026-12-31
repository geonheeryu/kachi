package me.rgunny.kachi.collector.adapter.inbound.outbox

import me.rgunny.kachi.collector.application.port.inbound.outbox.RelayCollectorOutboxUseCase
import me.rgunny.kachi.collector.application.port.outbound.lock.model.CollectorExecutionLock
import me.rgunny.kachi.collector.application.port.outbound.lock.model.ExecutionLockOutcome
import me.rgunny.kachi.collector.application.port.outbound.lock.ExecutionLockPort
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component

/**
 * relay 실행 요청을 받아 tick 겹침을 막고 유스케이스를 호출하는 executor.
 */
@Component
@ConditionalOnProperty(
    prefix = CollectorOutboxRelaySettings.PREFIX,
    name = ["enabled"],
    havingValue = "true"
)
class CollectorOutboxRelayExecutor(
    private val relayUseCase: RelayCollectorOutboxUseCase,
    private val executionLock: ExecutionLockPort
) {
    suspend fun execute(): CollectorOutboxRelayExecutionResult {
        // 1. lock을 얻은 요청만 relay 유스케이스를 실행한다.
        val outcome = executionLock.withLock(CollectorExecutionLock.OUTBOX_RELAY) {
            relayUseCase.relay()
        }

        // 2. lock의 결과를 이 진입점의 언어로 옮긴다.
        return when (outcome) {
            is ExecutionLockOutcome.Executed ->
                CollectorOutboxRelayFinished(outcome.value)

            is ExecutionLockOutcome.AlreadyHeld ->
                CollectorOutboxRelayAlreadyRunning(
                    runningRelay = RunningCollectorOutboxRelay(startedAt = outcome.holder.acquiredAt)
                )

            is ExecutionLockOutcome.Unavailable ->
                CollectorOutboxRelayLockUnavailable(outcome.cause)
        }
    }
}
