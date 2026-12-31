package me.rgunny.kachi.ai.application.port.outbound.outbox

import me.rgunny.kachi.ai.domain.outbox.AiOutbox

/**
 * 기록된 outbox 이벤트를 외부 broker로 내보내는 출력 포트.
 *
 * 재시도해도 결과가 같은 실패는 [me.rgunny.kachi.ai.application.exception.AiOutboxPublishException]에 `retryable = false`로 담아 던져야 한다.
 */
interface AiOutboxPublisherPort {

    suspend fun publish(outbox: AiOutbox)
}
