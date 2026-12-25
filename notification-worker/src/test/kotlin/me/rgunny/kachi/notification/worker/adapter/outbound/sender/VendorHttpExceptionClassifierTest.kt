package me.rgunny.kachi.notification.worker.adapter.outbound.sender

import io.netty.channel.ConnectTimeoutException
import io.netty.handler.timeout.ReadTimeoutException
import io.netty.handler.timeout.WriteTimeoutException
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@DisplayName("VendorHttpExceptionClassifier")
class VendorHttpExceptionClassifierTest {

    @Test
    @DisplayName("cause chain의 timeout 예외를 timeout으로 분류한다")
    fun timeoutCause() {
        val exceptions = listOf(
            SocketTimeoutException("socket timeout"),
            ConnectTimeoutException("connect timeout"),
            ReadTimeoutException.INSTANCE,
            WriteTimeoutException.INSTANCE,
            TimeoutException("reactor timeout"),
        )

        exceptions.forEach { timeout ->
            val wrapped = RuntimeException("vendor request failed", IllegalStateException("nested", timeout))

            assertTrue(
                VendorHttpExceptionClassifier.isTimeout(wrapped),
                "expected timeout for ${timeout::class.qualifiedName}",
            )
        }
    }

    @Test
    @DisplayName("timeout이 아닌 일반 예외는 timeout으로 분류하지 않는다")
    fun notTimeout() {
        val exception = RuntimeException("vendor request failed", IllegalArgumentException("bad request"))

        assertFalse(VendorHttpExceptionClassifier.isTimeout(exception))
    }

    @Test
    @DisplayName("예외 이름은 cause chain의 클래스 이름을 바깥에서 안쪽 순서로 잇고 예외 message를 싣지 않는다")
    fun exceptionNames() {
        val exception = RuntimeException("outer message", ConnectTimeoutException("inner message"))

        assertEquals("RuntimeException<-ConnectTimeoutException", VendorHttpExceptionClassifier.exceptionNames(exception))
    }

    @Test
    @DisplayName("cause chain에 순환이 있어도 판정과 예외 이름 만들기가 끝난다")
    fun cyclicCauseChain() {
        val outer = IllegalStateException("outer")
        val inner = IllegalArgumentException("inner", outer)
        outer.initCause(inner)

        assertFalse(VendorHttpExceptionClassifier.isTimeout(outer))
        assertEquals("IllegalStateException<-IllegalArgumentException", VendorHttpExceptionClassifier.exceptionNames(outer))
    }
}
