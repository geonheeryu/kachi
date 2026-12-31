package me.rgunny.kachi.story.adapter.inbound.messaging.exception

/**
 * 읽을 수 없거나 계약에 맞지 않거나 추론 서버가 거부한 기사 이벤트를 알리는 예외.
 */
class InvalidNewsCollectedMessageException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)
