package me.rgunny.kachi.notification.worker.adapter.outbound.sender

import io.netty.channel.ConnectTimeoutException
import io.netty.handler.timeout.ReadTimeoutException
import io.netty.handler.timeout.WriteTimeoutException
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.TimeoutException

/**
 * vendor HTTP 호출 중 발생한 예외의 공통 분류기이자 이름 표기.
 */
object VendorHttpExceptionClassifier {

    fun isTimeout(exception: Throwable): Boolean {
        return exception.hasCauseMatching {
            it is SocketTimeoutException ||
                it is ConnectTimeoutException ||
                it is ReadTimeoutException ||
                it is WriteTimeoutException ||
                it is TimeoutException
        }
    }

    /**
     * cause chain의 예외 클래스 이름을 바깥에서 안쪽 순서로 `<-`로 잇는 함수.
     *
     * 예외 message와 stack trace에는 요청 URI(webhook 주소, bot token이 든 경로)가 들 수 있어 실패 사유와 로그에는 이 이름만 남긴다.
     */
    fun exceptionNames(exception: Throwable): String {
        return causeChain(exception).joinToString(separator = "<-") { it.javaClass.simpleName.ifEmpty { it.javaClass.name } }
    }

    private fun Throwable.hasCauseMatching(predicate: (Throwable) -> Boolean): Boolean {
        return causeChain(this).any(predicate)
    }

    private fun causeChain(exception: Throwable): List<Throwable> {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        return generateSequence(exception) { it.cause }
            .takeWhile { visited.add(it) }
            .toList()
    }
}
