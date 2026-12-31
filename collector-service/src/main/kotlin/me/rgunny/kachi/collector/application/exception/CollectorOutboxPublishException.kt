package me.rgunny.kachi.collector.application.exception

/**
 * outbox 이벤트를 broker로 내보내지 못했을 때 발행 어댑터가 던지는 예외([retryable]이 `false`면 행은 DEAD로 감).
 */
class CollectorOutboxPublishException(
    errorCode: CollectorOutboxErrorCode,
    val retryable: Boolean,
    detail: String? = null,
    cause: Throwable? = null
) : CollectorException(errorCode, messageOf(errorCode, detail), cause)
