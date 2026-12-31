package me.rgunny.kachi.story.application.service.outbox

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.story.application.exception.StoryOutboxNotFoundException
import me.rgunny.kachi.story.application.exception.StoryOutboxNotRecoverableException
import me.rgunny.kachi.story.application.port.inbound.outbox.RecoverStoryOutboxUseCase
import me.rgunny.kachi.story.application.port.inbound.outbox.model.RecoverStoryOutboxCommand
import me.rgunny.kachi.story.application.port.inbound.outbox.model.RecoverStoryOutboxResult
import me.rgunny.kachi.story.application.port.inbound.outbox.model.StoryOutboxSummary
import me.rgunny.kachi.story.application.port.outbound.outbox.StoryOutboxPersistencePort
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import me.rgunny.kachi.story.domain.outbox.StoryOutboxStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * DEAD로 남은 행을 다시 발행 대상으로 되돌리는 유스케이스.
 */
@Service
class RecoverStoryOutboxService(
    private val outboxPersistencePort: StoryOutboxPersistencePort,
    private val clock: Clock
) : RecoverStoryOutboxUseCase {

    override suspend fun recover(command: RecoverStoryOutboxCommand): RecoverStoryOutboxResult {
        val outbox = outboxPersistencePort.findById(command.outboxId)
            ?: throw StoryOutboxNotFoundException(command.outboxId)

        // 1. 발행 대기 중이거나 이미 발행된 행은 복구 대상이 아니다.
        if (outbox.status != StoryOutboxStatus.DEAD) {
            throw StoryOutboxNotRecoverableException(command.outboxId, outbox.status)
        }

        val now = Instant.now(clock)
        logRecovery(outbox)
        val recovered = outbox.recoverToPending(now)

        // 2. 저장된 행이 DEAD일 때만 복구 결과를 쓴다.
        if (!outboxPersistencePort.recoverDead(recovered)) {
            log.warn("Outbox recovery lost the race with another recovery: id={}", outbox.id.value)

            throw StoryOutboxNotRecoverableException(command.outboxId, outbox.status)
        }

        return RecoverStoryOutboxResult(
            outbox = StoryOutboxSummary.from(recovered),
            recoveredAt = now
        )
    }

    private fun logRecovery(outbox: StoryOutbox) {
        log.info(
            "Recovering dead outbox: id={}, eventType={}, retryCount={}, lastError={}",
            outbox.id.value,
            outbox.eventType,
            outbox.retryCount,
            outbox.lastError
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(RecoverStoryOutboxService::class.java)
    }
}
