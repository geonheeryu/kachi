package me.rgunny.kachi.notification.worker.adapter.outbound.sender

/**
 * 요청의 첫 바이트가 vendor로 나가지 않은 채 끝난 요청 실패의 표시 예외.
 *
 * 요청 URI(webhook 주소, bot token이 든 경로)와 원인 예외의 message를 싣지 않는다.
 */
internal class RequestNotSentException(
    cause: Throwable,
) : RuntimeException(MESSAGE, cause) {

    private companion object {
        const val MESSAGE = "request not sent"
    }
}
