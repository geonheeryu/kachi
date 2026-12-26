package me.rgunny.kachi.notification.worker.adapter.outbound.sender

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.client.reactive.ClientHttpConnector
import org.springframework.http.client.reactive.ClientHttpResponse
import org.springframework.mock.http.client.reactive.MockClientHttpRequest
import org.springframework.mock.http.client.reactive.MockClientHttpResponse
import reactor.core.publisher.Mono
import reactor.test.StepVerifier
import java.net.ConnectException
import java.net.SocketException
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame

/**
 * 가짜 delegate로 요청 쓰기 콜백 호출 여부에 따른 감싸기를 확인하는 RequestNotSentMarkingConnector 테스트.
 */
@DisplayName("RequestNotSentMarkingConnector")
class RequestNotSentMarkingConnectorTest {

    @Test
    @DisplayName("콜백을 부르지 않고 실패하면 원인 예외를 RequestNotSentException으로 감싼다")
    fun wrapFailureBeforeCallback() {
        val cause = SocketException("Network is unreachable")
        val connector = RequestNotSentMarkingConnector(ClientHttpConnector { _, _, _ -> Mono.error(cause) })

        StepVerifier.create(connect(connector))
            .expectErrorSatisfies { error ->
                assertIs<RequestNotSentException>(error)
                assertSame(cause, error.cause)
            }
            .verify()
    }

    @Test
    @DisplayName("콜백을 부른 뒤 실패하면 원인 예외를 감싸지 않는다")
    fun passFailureAfterCallback() {
        val cause = ConnectException("Connection refused")
        val connector = RequestNotSentMarkingConnector(
            ClientHttpConnector { method, uri, callback ->
                callback.apply(MockClientHttpRequest(method, uri)).then(Mono.error(cause))
            }
        )

        StepVerifier.create(connect(connector))
            .expectErrorSatisfies { error -> assertSame(cause, error) }
            .verify()
    }

    @Test
    @DisplayName("첫 구독이 콜백을 부른 뒤 실패해도 콜백 없이 실패한 둘째 구독은 감싼다")
    fun trackCallbackPerSubscription() {
        val afterCallback = ConnectException("Connection refused")
        val beforeCallback = SocketException("Network is unreachable")
        val calls = AtomicInteger()
        val connector = RequestNotSentMarkingConnector(
            ClientHttpConnector { method, uri, callback ->
                if (calls.incrementAndGet() == 1) {
                    callback.apply(MockClientHttpRequest(method, uri)).then(Mono.error(afterCallback))
                } else {
                    Mono.error(beforeCallback)
                }
            }
        )
        val response = connect(connector)

        StepVerifier.create(response)
            .expectErrorSatisfies { error -> assertSame(afterCallback, error) }
            .verify()
        StepVerifier.create(response)
            .expectErrorSatisfies { error ->
                assertIs<RequestNotSentException>(error)
                assertSame(beforeCallback, error.cause)
            }
            .verify()
    }

    @Test
    @DisplayName("성공 응답은 그대로 돌려준다")
    fun passSuccessResponse() {
        val response = MockClientHttpResponse(HttpStatus.OK)
        val connector = RequestNotSentMarkingConnector(
            ClientHttpConnector { method, uri, callback ->
                callback.apply(MockClientHttpRequest(method, uri)).thenReturn<ClientHttpResponse>(response)
            }
        )

        StepVerifier.create(connect(connector))
            .expectNextMatches { it === response }
            .verifyComplete()
    }

    @Test
    @DisplayName("RequestNotSentException의 message에는 요청 URI와 원인 예외의 message가 없다")
    fun messageWithoutUriAndCauseMessage() {
        val causeMessage = "Network is unreachable: $ADDRESS_MARKER"
        val connector = RequestNotSentMarkingConnector(
            ClientHttpConnector { _, _, _ -> Mono.error(SocketException(causeMessage)) }
        )

        StepVerifier.create(connect(connector))
            .expectErrorSatisfies { error ->
                val message = assertIs<RequestNotSentException>(error).message.orEmpty()
                assertFalse(message.contains(ADDRESS_MARKER))
                assertFalse(message.contains(causeMessage))
                assertFalse(message.contains("Network is unreachable"))
            }
            .verify()
    }

    private fun connect(connector: ClientHttpConnector): Mono<ClientHttpResponse> {
        return connector.connect(HttpMethod.POST, URI.create(ADDRESS_MARKER)) { request -> request.setComplete() }
    }

    private companion object {
        const val ADDRESS_MARKER = "https://hooks.slack.test/services/address-marker"
    }
}
