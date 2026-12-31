package me.rgunny.kachi.ai.adapter.outbound.llm.openai

import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFilterFunction
import org.springframework.web.reactive.function.client.ExchangeFunction
import reactor.core.publisher.Mono
import java.time.Duration

/**
 * 모델 하나의 WebClient에 붙는 응답 timeout 필터.
 */
class OpenAiResponseTimeout(
    private val timeout: Duration
) : ExchangeFilterFunction {

    override fun filter(request: ClientRequest, next: ExchangeFunction): Mono<ClientResponse> {
        return next.exchange(request).timeout(timeout)
    }
}
