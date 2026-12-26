package me.rgunny.kachi.notification.worker.adapter.outbound.sender.slack

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.slack.dto.SlackWebhookRequest
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.slack.dto.SlackWebhookResult
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.net.URI

/**
 * Slack incoming webhook HTTP 호출. webhook URL은 수신 주소이므로 호출마다 받는다.
 */
internal class SlackWebhookClient(
    private val webClient: WebClient,
) {

    suspend fun send(webhookUri: URI, text: String): SlackWebhookResult {
        return webClient.post()
            .uri(webhookUri)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(SlackWebhookRequest(text = text))
            .exchangeToMono { clientResponse ->
                Mono.just(
                    SlackWebhookResult(
                        statusCode = clientResponse.statusCode().value(),
                        retryAfterMillis = retryAfterMillis(clientResponse.headers().asHttpHeaders()),
                    )
                )
            }
            .awaitSingle()
    }

    private fun retryAfterMillis(headers: HttpHeaders): Long? {
        return headers.getFirst(HttpHeaders.RETRY_AFTER)
            ?.toLongOrNull()
            ?.takeIf { it in 0..MAX_RETRY_AFTER_SECONDS }
            ?.let { it * 1000 }
    }

    private companion object {
        /** millis로 바꿔도 Long을 넘지 않는 가장 큰 초. */
        const val MAX_RETRY_AFTER_SECONDS = Long.MAX_VALUE / 1000
    }
}
