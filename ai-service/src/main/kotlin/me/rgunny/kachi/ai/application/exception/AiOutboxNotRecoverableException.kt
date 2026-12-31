package me.rgunny.kachi.ai.application.exception

import me.rgunny.kachi.ai.domain.outbox.AiOutboxId
import me.rgunny.kachi.ai.domain.outbox.AiOutboxStatus

/**
 * DEAD가 아닌 행을 복구하려 했을 때의 실패.
 */
class AiOutboxNotRecoverableException(
    id: AiOutboxId,
    status: AiOutboxStatus
) : AiException(
    errorCode = AiOutboxErrorCode.OUTBOX_NOT_RECOVERABLE,
    message = messageOf(AiOutboxErrorCode.OUTBOX_NOT_RECOVERABLE, "id=${id.value}, status=$status")
)
