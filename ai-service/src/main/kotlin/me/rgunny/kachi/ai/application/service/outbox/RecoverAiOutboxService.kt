package me.rgunny.kachi.ai.application.service.outbox

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.exception.AiOutboxNotFoundException
import me.rgunny.kachi.ai.application.exception.AiOutboxNotRecoverableException
import me.rgunny.kachi.ai.application.port.inbound.outbox.RecoverAiOutboxUseCase
import me.rgunny.kachi.ai.application.port.inbound.outbox.model.AiOutboxSummary
import me.rgunny.kachi.ai.application.port.inbound.outbox.model.RecoverAiOutboxCommand
import me.rgunny.kachi.ai.application.port.inbound.outbox.model.RecoverAiOutboxResult
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxPersistencePort
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.outbox.AiOutboxStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * DEAD로 남은 행을 다시 발행 대상으로 되돌리는 유스케이스.
 */
@Service
class RecoverAiOutboxService(
    private val outboxPersistencePort: AiOutboxPersistencePort,
    private val clock: Clock
) : RecoverAiOutboxUseCase {

    override suspend fun recover(command: RecoverAiOutboxCommand): RecoverAiOutboxResult {
        val outbox = outboxPersistencePort.findById(command.outboxId)
            ?: throw AiOutboxNotFoundException(command.outboxId)

        // 1. 발행 대기 중이거나 이미 발행된 행은 복구 대상이 아니다.
        if (outbox.status != AiOutboxStatus.DEAD) {
            throw AiOutboxNotRecoverableException(command.outboxId, outbox.status)
        }

        val now = Instant.now(clock)
        logRecovery(outbox)
        val recovered = outbox.recoverToPending(now)

        // 2. 저장된 행이 DEAD일 때만 복구 결과를 쓴다.
        if (!outboxPersistencePort.recoverDead(recovered)) {
            log.warn("Outbox recovery lost the race with another recovery: id={}", outbox.id.value)

            throw AiOutboxNotRecoverableException(command.outboxId, outbox.status)
        }

        return RecoverAiOutboxResult(
            outbox = AiOutboxSummary.from(recovered),
            recoveredAt = now
        )
    }

    private fun logRecovery(outbox: AiOutbox) {
        log.info(
            "Recovering dead outbox: id={}, eventType={}, retryCount={}, lastError={}",
            outbox.id.value,
            outbox.eventType,
            outbox.retryCount,
            outbox.lastError
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(RecoverAiOutboxService::class.java)
    }
}
