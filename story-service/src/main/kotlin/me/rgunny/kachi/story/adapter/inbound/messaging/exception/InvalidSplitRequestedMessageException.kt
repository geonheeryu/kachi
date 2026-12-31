package me.rgunny.kachi.story.adapter.inbound.messaging.exception

/**
 * 읽을 수 없거나 계약에 맞지 않는 분리 요청을 알리는 예외.
 */
class InvalidSplitRequestedMessageException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)
