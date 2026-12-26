package me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram.dto.TelegramApiResponse
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram.dto.TelegramOkState
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram.dto.TelegramResponseParameters
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram.dto.TelegramSendMessageRequest
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram.dto.TelegramSendMessageResult
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.bodyToMono
import reactor.core.publisher.Mono

internal class TelegramSendMessageClient(
    private val webClient: WebClient,
    private val botToken: String,
    private val sendMessagePath: String,
) {

    suspend fun sendMessage(chatId: String, text: String): TelegramSendMessageResult {
        return webClient.post()
            .uri("/bot$botToken$sendMessagePath")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(
                TelegramSendMessageRequest(
                    chatId = chatId,
                    text = text,
                )
            )
            .exchangeToMono { clientResponse ->
                val statusCode = clientResponse.statusCode().value()
                clientResponse.bodyToMono<TelegramApiResponse>()
                    .map { body -> bodyReadResult(statusCode, body) }
                    // 해석하지 못한 body(빈 body와 같이 status만 남김)
                    .onErrorResume(Exception::class.java) { Mono.empty() }
                    .defaultIfEmpty(bodyUnreadResult(statusCode))
            }
            .awaitSingle()
    }

    private fun bodyReadResult(statusCode: Int, body: TelegramApiResponse): TelegramSendMessageResult {
        return TelegramSendMessageResult(
            statusCode = statusCode,
            ok = okState(body.ok),
            errorCode = body.errorCode,
            description = body.description,
            retryAfterMillis = retryAfterMillis(body.parameters),
        )
    }

    private fun bodyUnreadResult(statusCode: Int): TelegramSendMessageResult {
        return TelegramSendMessageResult(
            statusCode = statusCode,
            ok = TelegramOkState.UNCONFIRMED,
            errorCode = null,
            description = null,
            retryAfterMillis = null,
        )
    }

    private fun okState(ok: Boolean?): TelegramOkState {
        return when (ok) {
            true -> TelegramOkState.OK
            false -> TelegramOkState.NOT_OK
            null -> TelegramOkState.UNCONFIRMED
        }
    }

    private fun retryAfterMillis(parameters: TelegramResponseParameters?): Long? {
        return parameters?.retryAfter
            ?.takeIf { it in 0..MAX_RETRY_AFTER_SECONDS }
            ?.let { it * 1000 }
    }

    private companion object {
        /** millis로 바꿔도 Long을 넘지 않는 가장 큰 초. */
        const val MAX_RETRY_AFTER_SECONDS = Long.MAX_VALUE / 1000
    }
}
