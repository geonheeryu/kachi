package me.rgunny.kachi.ai.adapter.outbound.llm.openai

import io.netty.channel.ConnectTimeoutException
import io.netty.handler.timeout.ReadTimeoutException
import io.netty.handler.timeout.WriteTimeoutException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException

/**
 * WebClient 호출 중 발생한 예외가 timeout인지 판정하는 classifier.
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
