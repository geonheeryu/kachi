package me.rgunny.kachi.ai.adapter.outbound.llm.openai

import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletionClient
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmConnectionSettings
import me.rgunny.kachi.ai.domain.llm.LlmModel
import org.springframework.web.reactive.function.client.WebClient
import java.time.Duration

/**
 * 제공자 하나의 연결을 쥐고 그 제공자의 모델마다 [OpenAiChatClient]를 만드는 factory.
 */
class OpenAiChatClientFactory(
    settings: LlmConnectionSettings
) {
    private val providerWebClient: WebClient = OpenAiWebClients.forProvider(
        baseUrl = settings.baseUrl,
        apiKey = settings.apiKey,
        connectTimeout = settings.connectTimeout
    )

    fun create(
        model: LlmModel,
        responseTimeout: Duration
    ): LlmCompletionClient {
        return OpenAiChatClient(
            webClient = OpenAiWebClients.forModel(
                providerWebClient = providerWebClient,
                responseTimeout = responseTimeout
            ),
            model = model
        )
    }
}
