package me.rgunny.kachi.collector.application.service.outbox

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.collector.application.exception.CollectorOutboxNotFoundException
import me.rgunny.kachi.collector.application.exception.CollectorOutboxNotRecoverableException
import me.rgunny.kachi.collector.application.port.inbound.outbox.RecoverCollectorOutboxUseCase
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.CollectorOutboxSummary
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.RecoverCollectorOutboxCommand
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.RecoverCollectorOutboxResult
import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxPersistencePort
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * DEAD로 남은 행을 다시 발행 대상으로 되돌리는 유스케이스.
 */
@Service
class RecoverCollectorOutboxService(
    private val outboxPersistencePort: CollectorOutboxPersistencePort,
    private val clock: Clock
) : RecoverCollectorOutboxUseCase {

    override suspend fun recover(command: RecoverCollectorOutboxCommand): RecoverCollectorOutboxResult {
        val outbox = outboxPersistencePort.findById(command.outboxId)
            ?: throw CollectorOutboxNotFoundException(command.outboxId)

        // 1. 발행 대기 중이거나 이미 발행된 행은 복구 대상이 아니다.
        if (outbox.status != CollectorOutboxStatus.DEAD) {
            throw CollectorOutboxNotRecoverableException(command.outboxId, outbox.status)
        }

        val now = Instant.now(clock)
        logRecovery(outbox)
        val recovered = outbox.recoverToPending(now)

        // 2. 그사이 다른 복구가 끝나 저장하지 못했으면 실패로 끝낸다.
        if (!outboxPersistencePort.recoverDead(recovered)) {
            log.warn("Outbox recovery lost the race with another recovery: id={}", outbox.id.value)

            throw CollectorOutboxNotRecoverableException(command.outboxId, outbox.status)
        }

        return RecoverCollectorOutboxResult(
            outbox = CollectorOutboxSummary.from(recovered),
            recoveredAt = now
        )
    }

    private fun logRecovery(outbox: CollectorOutbox) {
        log.info(
            "Recovering dead outbox: id={}, eventType={}, retryCount={}, lastError={}",
            outbox.id.value,
            outbox.eventType,
            outbox.retryCount,
            outbox.lastError
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(RecoverCollectorOutboxService::class.java)
    }
}
