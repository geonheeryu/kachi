package me.rgunny.kachi.ai.adapter.outbound.llm.openai

import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletionClient
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmConnectionSettings
import me.rgunny.kachi.ai.domain.llm.LlmModel
import org.springframework.web.reactive.function.client.WebClient
import java.time.Duration

/**
 * 제공자 하나의 연결을 쥐고 그 제공자의 모델마다 [OpenAiChatClient]를 만드는 factory.
 *
 * 제공자 WebClient는 생성할 때 한 번 만든다.
 * [create]가 주는 client들은 그 연결 설정을 함께 쓰고 응답 timeout만 따로 갖는다.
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
