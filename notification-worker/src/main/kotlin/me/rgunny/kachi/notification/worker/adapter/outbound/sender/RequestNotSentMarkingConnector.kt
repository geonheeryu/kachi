package me.rgunny.kachi.notification.worker.adapter.outbound.sender

import org.springframework.http.HttpMethod
import org.springframework.http.client.reactive.ClientHttpConnector
import org.springframework.http.client.reactive.ClientHttpRequest
import org.springframework.http.client.reactive.ClientHttpResponse
import reactor.core.publisher.Mono
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Function

/**
 * 요청 쓰기 콜백이 불리기 전의 실패를 [RequestNotSentException]으로 감싸는 [ClientHttpConnector] decorator.
 *
 * 콜백 앞에서 vendor로 나가는 바이트가 없다는 전제는 HTTP/1.1이고 proxy와 redirect를 쓰지 않는 구성에서만 성립한다 (ADR 061).
 */
internal class RequestNotSentMarkingConnector(
    private val delegate: ClientHttpConnector,
) : ClientHttpConnector {

    override fun connect(
        method: HttpMethod,
        uri: URI,
        requestCallback: Function<in ClientHttpRequest, Mono<Void>>,
    ): Mono<ClientHttpResponse> {
        // 구독마다 새로 기록하는 콜백 호출 여부
        return Mono.defer {
            val writeStarted = AtomicBoolean(false)
            delegate.connect(method, uri) { request ->
                writeStarted.set(true)
                requestCallback.apply(request)
            }
                .onErrorMap({ !writeStarted.get() }) { RequestNotSentException(it) }
        }
    }
}
