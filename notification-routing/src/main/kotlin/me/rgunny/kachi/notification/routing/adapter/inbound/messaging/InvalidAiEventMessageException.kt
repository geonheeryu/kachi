package me.rgunny.kachi.notification.routing.adapter.inbound.messaging

/**
 * 읽을 수 없거나 routing command로 옮길 수 없는 ai 이벤트를 알리는 예외.
 */
class InvalidAiEventMessageException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
