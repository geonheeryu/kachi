package me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord

import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationCommand
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.retry.FailureCategory
import me.rgunny.kachi.notification.domain.retry.RetryFailureCode
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.sentBody
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFunction
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientRequestException
import reactor.core.publisher.Mono
import java.net.SocketException
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@DisplayName("DiscordNotificationSender")
@ExtendWith(OutputCaptureExtension::class)
class DiscordNotificationSenderTest {

    @Test
    @DisplayName("DISCORD 채널만 지원한다")
    fun supportsDiscordOnly() {
        val sender = senderOf(HttpStatus.NO_CONTENT)

        assertTrue(sender.supports(NotificationChannel.DISCORD))
        assertFalse(sender.supports(NotificationChannel.EMAIL))
    }

    @Test
    @DisplayName("2xx 응답은 성공으로 분류한다")
    fun success() = runBlocking {
        val exchange = CapturingExchangeFunction(HttpStatus.NO_CONTENT)
        val sender = senderOf(exchange)

        val result = sender.send(command())

        assertIs<SendNotificationResult.Success>(result)
        assertEquals("https://discord.test/api/webhooks/test", exchange.request.url().toString())
    }

    @Test
    @DisplayName("본문에 호출이 있어도 아무도 호출하지 않는다")
    fun mentionNobody() = runBlocking {
        val exchange = CapturingExchangeFunction(HttpStatus.NO_CONTENT)

        senderOf(exchange).send(command(message = "@everyone"))

        assertEquals("""{"content":"@everyone","allowed_mentions":{"parse":[]}}""", exchange.request.sentBody())
    }

    @Test
    @DisplayName("429 응답은 rate limit 실패로 분류하고 Retry-After를 millis로 변환한다")
    fun rateLimitedByRetryAfter() = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.TOO_MANY_REQUESTS,
                headers = mapOf(HttpHeaders.RETRY_AFTER to "7"),
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.RateLimited>(result).failure
        assertEquals(RetryFailureCode.VENDOR_RATE_LIMITED.code, failure.code)
        assertEquals(429, failure.statusCode)
        assertEquals(7_000, failure.retryAfterMillis)
    }

    @Test
    @DisplayName("Retry-After가 없으면 X-RateLimit-Reset-After 소수 초를 millis로 올림 변환한다")
    fun rateLimitedByResetAfter() = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.TOO_MANY_REQUESTS,
                headers = mapOf("X-RateLimit-Reset-After" to "1.234"),
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.RateLimited>(result).failure
        assertEquals(RetryFailureCode.VENDOR_RATE_LIMITED.code, failure.code)
        assertEquals(429, failure.statusCode)
        assertEquals(1_234, failure.retryAfterMillis)
    }

    @Test
    @DisplayName("rate limit header가 없으면 body retry_after 소수 초를 millis로 올림 변환한다")
    fun rateLimitedByBodyRetryAfter() = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.TOO_MANY_REQUESTS,
                body = """{"retry_after":1.234}""",
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.RateLimited>(result).failure
        assertEquals(RetryFailureCode.VENDOR_RATE_LIMITED.code, failure.code)
        assertEquals(429, failure.statusCode)
        assertEquals(1_234, failure.retryAfterMillis)
    }

    @Test
    @DisplayName("5xx 응답은 transient failure로 분류한다")
    fun transientFailure() = runBlocking {
        val sender = senderOf(HttpStatus.INTERNAL_SERVER_ERROR)

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertEquals(RetryFailureCode.VENDOR_TRANSIENT_ERROR.code, failure.code)
        assertEquals(500, failure.statusCode)
    }

    @Test
    @DisplayName("일반 4xx 응답은 permanent validation failure로 분류한다")
    fun permanentFailure() = runBlocking {
        val sender = senderOf(HttpStatus.NOT_FOUND)

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("DISCORD_WEBHOOK_PERMANENT_ERROR", failure.code)
        assertEquals(404, failure.statusCode)
        assertEquals(FailureCategory.VALIDATION_ERROR, failure.category)
    }

    @Test
    @DisplayName("401/403 응답은 permanent authorization failure로 분류한다")
    fun authorizationFailure() = runBlocking {
        val sender = senderOf(HttpStatus.FORBIDDEN)

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("DISCORD_WEBHOOK_PERMANENT_ERROR", failure.code)
        assertEquals(403, failure.statusCode)
        assertEquals(FailureCategory.AUTHORIZATION_ERROR, failure.category)
    }

    @Test
    @DisplayName("예외를 실패로 바꿀 때 실패 메시지와 로그에 webhook URL을 남기지 않는다")
    fun failureWithoutRequestUri(output: CapturedOutput) = runBlocking {
        val requestFailure = senderOf(ExchangeFunction { request ->
            Mono.error(
                WebClientRequestException(
                    SocketException("Connection reset: ${request.url()}"),
                    request.method(),
                    request.url(),
                    request.headers(),
                )
            )
        }).send(command())
        val unexpectedFailure = senderOf(ExchangeFunction { request ->
            Mono.error(IllegalStateException("unexpected response from ${request.url()}"))
        }).send(command())

        assertEquals(
            "discord webhook request failed. exception=WebClientRequestException<-SocketException",
            assertIs<SendNotificationResult.TransientFailure>(requestFailure).failure.message,
        )
        val unexpectedMessage = assertIs<SendNotificationResult.TransientFailure>(unexpectedFailure).failure.message
        assertContains(unexpectedMessage, "discord webhook unknown error. exception=IllegalStateException")
        assertFalse(unexpectedMessage.contains("https://discord.test/api/webhooks/test"))
        assertContains(output.out, "exception=IllegalStateException")
        assertFalse(output.out.contains("https://discord.test/api/webhooks/test"))
    }

    private fun senderOf(status: HttpStatus): DiscordNotificationSender {
        return senderOf(CapturingExchangeFunction(status))
    }

    private fun senderOf(exchangeFunction: ExchangeFunction): DiscordNotificationSender {
        return DiscordNotificationSender(
            client = DiscordWebhookClient(
                webClient = WebClient.builder()
                    .exchangeFunction(exchangeFunction)
                    .build(),
            ),
        )
    }

    private fun command(message: String = "hello"): SendNotificationCommand {
        return SendNotificationCommand(
            notificationId = NotificationId.newId(),
            channel = NotificationChannel.DISCORD,
            address = "https://discord.test/api/webhooks/test",
            message = message,
            idempotencyKey = "idempotency-key",
        )
    }

    private class CapturingExchangeFunction(
        private val status: HttpStatus,
        private val headers: Map<String, String> = emptyMap(),
        private val body: String = "",
    ) : ExchangeFunction {

        lateinit var request: ClientRequest

        override fun exchange(request: ClientRequest): Mono<ClientResponse> {
            this.request = request

            val responseBuilder = ClientResponse.create(status)
            headers.forEach { (name, value) -> responseBuilder.header(name, value) }
            if (body.isNotBlank()) {
                responseBuilder.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            }
            return Mono.just(responseBuilder.body(body).build())
        }
    }
}
