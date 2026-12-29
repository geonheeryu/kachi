package me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord.dto.DiscordWebhookErrorResponse
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord.dto.DiscordWebhookRequest
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord.dto.DiscordWebhookResult
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI

/**
 * Discord incoming webhook HTTP 호출. webhook URL은 수신 주소이므로 호출마다 받는다.
 */
internal class DiscordWebhookClient(
    private val webClient: WebClient,
) {

    suspend fun send(webhookUri: URI, content: String): DiscordWebhookResult {
        return webClient.post()
            .uri(webhookUri)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(DiscordWebhookRequest(content = content))
            .exchangeToMono { clientResponse ->
                val statusCode = clientResponse.statusCode().value()
                val retryAfterMillis = retryAfterMillis(clientResponse.headers().asHttpHeaders())
                if (statusCode != HTTP_TOO_MANY_REQUESTS || retryAfterMillis != null) {
                    return@exchangeToMono Mono.just(
                        DiscordWebhookResult(
                            statusCode = statusCode,
                            retryAfterMillis = retryAfterMillis,
                        )
                    )
                }

                clientResponse.bodyToMono(DiscordWebhookErrorResponse::class.java)
                    .map { body ->
                        DiscordWebhookResult(
                            statusCode = statusCode,
                            retryAfterMillis = retryAfterMillis(body.retryAfter),
                        )
                    }
                    // 해석하지 못한 body나 retry_after(값 없음으로 취급)
                    .onErrorResume(Exception::class.java) { Mono.empty() }
                    .defaultIfEmpty(DiscordWebhookResult(statusCode = statusCode, retryAfterMillis = null))
            }
            .awaitSingle()
    }

    private fun retryAfterMillis(headers: HttpHeaders): Long? {
        return headers.getFirst(HttpHeaders.RETRY_AFTER)
            ?.let(::secondsToMillis)
            ?: headers.getFirst(DISCORD_RESET_AFTER_HEADER)
                ?.let(::secondsToMillis)
    }

    private fun retryAfterMillis(retryAfter: BigDecimal?): Long? {
        return retryAfter
            ?.takeIf { it >= BigDecimal.ZERO }
            ?.let(::secondsToMillis)
    }

    private fun secondsToMillis(value: String): Long? {
        return runCatching {
            BigDecimal(value)
                .takeIf { it >= BigDecimal.ZERO }
                ?.let(::secondsToMillis)
        }.getOrNull()
    }

    private fun secondsToMillis(value: BigDecimal): Long {
        return value
            .multiply(MILLIS_PER_SECOND)
            .setScale(0, RoundingMode.CEILING)
            .longValueExact()
    }

    private companion object {
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val DISCORD_RESET_AFTER_HEADER = "X-RateLimit-Reset-After"
        val MILLIS_PER_SECOND: BigDecimal = BigDecimal.valueOf(1000)
    }
}
