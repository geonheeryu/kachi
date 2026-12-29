package me.rgunny.kachi.notification.worker.adapter.outbound.sender

import io.netty.channel.ConnectTimeoutException
import java.util.Collections
import java.util.IdentityHashMap

/**
 * vendor HTTP 호출의 요청 예외가 요청을 보내기 전의 실패인지 판정하는 공통 분류기.
 *
 * vendor별 HTTP status와 body 해석은 각 sender의 몫이고, 여기서는 cause chain만 본다.
 */
object VendorHttpExceptionClassifier {

    /**
     * 요청의 첫 바이트가 나가지 않았는지 cause chain의 [RequestNotSentException]으로 판정하는 함수.
     *
     * false면 요청이 나갔을 수 있다.
     */
    fun isNotSent(exception: Throwable): Boolean {
        return causeChain(exception).any { it is RequestNotSentException }
    }

    fun isConnectTimeout(exception: Throwable): Boolean {
        return causeChain(exception).any { it is ConnectTimeoutException }
    }

    /**
     * cause chain의 예외 클래스 이름을 바깥에서 안쪽 순서로 `<-`로 잇는 함수.
     *
     * 예외 message와 stack trace에는 요청 URI(webhook 주소, bot token이 든 경로)가 들 수 있어 실패 사유와 로그에는 이 이름만 남긴다.
     */
    fun exceptionNames(exception: Throwable): String {
        return causeChain(exception).joinToString(separator = "<-") { it.javaClass.simpleName.ifEmpty { it.javaClass.name } }
    }

    private fun causeChain(exception: Throwable): List<Throwable> {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        return generateSequence(exception) { it.cause }
            .takeWhile { visited.add(it) }
            .toList()
    }
}
