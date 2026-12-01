package me.rgunny.kachi.ai.adapter.outbound.llm.openai

import io.netty.channel.ConnectTimeoutException
import io.netty.handler.timeout.ReadTimeoutException
import io.netty.handler.timeout.WriteTimeoutException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException

/**
 * WebClient 호출 중 발생한 예외가 timeout인지 판정하는 classifier.
 *
 * HTTP status와 body 해석은 [OpenAiChatClient]가 하고, 여기서는 Netty·WebClient 계층의 timeout만 본다.
 * timeout은 예외 체인의 어느 깊이에서든 나올 수 있어 cause를 끝까지 훑는다.
 */
object OpenAiHttpExceptionClassifier {

    fun isTimeout(exception: Throwable): Boolean {
        return exception.hasCauseMatching {
            it is SocketTimeoutException ||
                it is ConnectTimeoutException ||
                it is ReadTimeoutException ||
                it is WriteTimeoutException ||
                it is TimeoutException
        }
    }

    private fun Throwable.hasCauseMatching(predicate: (Throwable) -> Boolean): Boolean {
        var current: Throwable? = this
        while (current != null) {
            if (predicate(current)) {
                return true
            }
            current = current.cause
        }
        return false
    }
}
