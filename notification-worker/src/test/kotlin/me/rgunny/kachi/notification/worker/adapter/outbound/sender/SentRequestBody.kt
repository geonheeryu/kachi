package me.rgunny.kachi.notification.worker.adapter.outbound.sender

import org.springframework.mock.http.client.reactive.MockClientHttpRequest
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ExchangeStrategies

/** 채널로 보낸 요청의 JSON 본문을 읽는 함수. */
internal fun ClientRequest.sentBody(): String {
    val sent = MockClientHttpRequest(method(), url())
    writeTo(sent, ExchangeStrategies.withDefaults()).block()
    return requireNotNull(sent.bodyAsString.block())
}
