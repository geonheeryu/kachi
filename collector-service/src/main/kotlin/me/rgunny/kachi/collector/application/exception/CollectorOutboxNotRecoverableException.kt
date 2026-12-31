package me.rgunny.kachi.collector.application.exception

import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxId
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus

/**
 * DEAD가 아니거나 그사이 다른 복구가 끝난 행을 복구하려 했을 때의 실패.
 */
class CollectorOutboxNotRecoverableException(
    id: CollectorOutboxId,
    status: CollectorOutboxStatus
) : CollectorException(
    errorCode = CollectorOutboxErrorCode.OUTBOX_NOT_RECOVERABLE,
    message = messageOf(CollectorOutboxErrorCode.OUTBOX_NOT_RECOVERABLE, "id=${id.value}, status=$status")
)
