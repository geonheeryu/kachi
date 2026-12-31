package me.rgunny.kachi.ai.adapter.outbound.llm.openai

import io.netty.channel.ChannelOption
import org.springframework.http.HttpHeaders
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.web.reactive.function.client.WebClient
import reactor.netty.http.client.HttpClient
import java.time.Duration

/**
 * OpenAI 규격 호출용 WebClient를 두 층으로 만드는 factory.
 */
object OpenAiWebClients {

    /** 응답 body를 메모리에 받는 상한. */
    const val MAX_IN_MEMORY_SIZE = 512 * 1024

    fun forProvider(
        baseUrl: String,
        apiKey: String,
        connectTimeout: Duration
    ): WebClient {
        val httpClient = HttpClient.create()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectTimeout.toMillis().toInt())

        val builder = WebClient.builder()
            .baseUrl(baseUrl)
            .clientConnector(ReactorClientHttpConnector(httpClient))
            .codecs { it.defaultCodecs().maxInMemorySize(MAX_IN_MEMORY_SIZE) }

        // 인증이 없는 제공자(self-hosted)에는 헤더를 싣지 않는다.
        if (apiKey.isNotBlank()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer $apiKey")
        }

        return builder.build()
    }

    fun forModel(
        providerWebClient: WebClient,
        responseTimeout: Duration
    ): WebClient {
        return providerWebClient.mutate()
            .filter(OpenAiResponseTimeout(responseTimeout))
            .build()
    }
}
