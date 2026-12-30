package me.rgunny.kachi.notification.worker.support

import me.rgunny.kachi.notification.worker.adapter.outbound.sender.RequestNotSentException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFunction
import org.springframework.web.reactive.function.client.WebClientRequestException
import reactor.core.publisher.Mono
import java.net.URI
import java.time.Duration

/**
 * 외부 서비스 호출 adapter 테스트에서 실제 네트워크 없이 응답을 고정하는 ExchangeFunction.
 */
fun jsonExchangeFunction(
    responseBody: String,
    status: HttpStatus = HttpStatus.OK,
    delay: Duration = Duration.ZERO,
): ExchangeFunction {
    return ExchangeFunction {
        Mono.just(
            ClientResponse.create(status)
                .header("Content-Type", "application/json")
                .body(responseBody)
                .build()
        ).delayElement(delay)
    }
}

/**
 * 고정 응답을 돌려주면서 보낸 요청을 보관하는 ExchangeFunction.
 */
class CapturingJsonExchangeFunction(
    private val body: String,
    private val status: HttpStatus = HttpStatus.OK,
) : ExchangeFunction {

    lateinit var request: ClientRequest
    var exchangeCount = 0

    override fun exchange(request: ClientRequest): Mono<ClientResponse> {
        this.request = request
        exchangeCount += 1
        return Mono.just(
            ClientResponse.create(status)
                .header("Content-Type", "application/json")
                .body(body)
                .build()
        )
    }
}

/**
 * 응답 대신 주어진 예외로 끝나는 ExchangeFunction.
 */
fun failingExchangeFunction(exception: Throwable): ExchangeFunction {
    return ExchangeFunction { Mono.error(exception) }
}

/**
 * connector의 요청 예외를 감싼 WebClientRequestException을 만드는 함수.
 */
fun webClientRequestException(cause: Throwable, uri: String): WebClientRequestException {
    return WebClientRequestException(cause, HttpMethod.POST, URI.create(uri), HttpHeaders())
}

/**
 * 요청 쓰기 전의 실패 표시([RequestNotSentException])를 감싼 WebClientRequestException을 만드는 함수.
 */
internal fun requestNotSentException(cause: Throwable, uri: String): WebClientRequestException {
    return webClientRequestException(RequestNotSentException(cause), uri)
}
