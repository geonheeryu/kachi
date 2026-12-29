package me.rgunny.kachi.notification.worker.adapter.outbound.sender.slack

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

@DisplayName("SlackNotificationSender")
@ExtendWith(OutputCaptureExtension::class)
class SlackNotificationSenderTest {

    @Test
    @DisplayName("SLACK 채널만 지원한다")
    fun supportsSlackOnly() {
        val sender = senderOf(HttpStatus.OK)

        assertTrue(sender.supports(NotificationChannel.SLACK))
        assertFalse(sender.supports(NotificationChannel.EMAIL))
    }

    @Test
    @DisplayName("2xx 응답은 성공으로 분류한다")
    fun success() = runBlocking {
        val exchange = CapturingExchangeFunction(HttpStatus.OK)
        val sender = senderOf(exchange)

        val result = sender.send(command())

        assertIs<SendNotificationResult.Success>(result)
        assertEquals("https://hooks.slack.test/services/test", exchange.request.url().toString())
    }

    @Test
    @DisplayName("Slack의 제어 문자는 보이는 글자로 바꿔 보낸다")
    fun escapeControlCharacters() = runBlocking {
        val exchange = CapturingExchangeFunction(HttpStatus.OK)

        senderOf(exchange).send(command(message = "<!channel> R&D &lt; <https://a.test|b>"))

        assertEquals(
            """{"text":"&lt;!channel&gt; R&amp;D &amp;lt; &lt;https://a.test|b&gt;"}""",
            exchange.request.sentBody()
        )
    }

    @Test
    @DisplayName("429 응답은 rate limit 실패로 분류하고 Retry-After를 millis로 변환한다")
    fun rateLimited() = runBlocking {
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
        val sender = senderOf(HttpStatus.BAD_REQUEST)

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("SLACK_WEBHOOK_PERMANENT_ERROR", failure.code)
        assertEquals(400, failure.statusCode)
        assertEquals(FailureCategory.VALIDATION_ERROR, failure.category)
    }

    @Test
    @DisplayName("401/403 응답은 permanent authorization failure로 분류한다")
    fun authorizationFailure() = runBlocking {
        val sender = senderOf(HttpStatus.FORBIDDEN)

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("SLACK_WEBHOOK_PERMANENT_ERROR", failure.code)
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
            "slack webhook request failed. exception=WebClientRequestException<-SocketException",
            assertIs<SendNotificationResult.TransientFailure>(requestFailure).failure.message,
        )
        val unexpectedMessage = assertIs<SendNotificationResult.TransientFailure>(unexpectedFailure).failure.message
        assertContains(unexpectedMessage, "slack webhook unknown error. exception=IllegalStateException")
        assertFalse(unexpectedMessage.contains("https://hooks.slack.test/services/test"))
        assertContains(output.out, "exception=IllegalStateException")
        assertFalse(output.out.contains("https://hooks.slack.test/services/test"))
    }

    private fun senderOf(status: HttpStatus): SlackNotificationSender {
        return senderOf(CapturingExchangeFunction(status))
    }

    private fun senderOf(exchangeFunction: ExchangeFunction): SlackNotificationSender {
        return SlackNotificationSender(
            client = SlackWebhookClient(
                webClient = WebClient.builder()
                    .exchangeFunction(exchangeFunction)
                    .build(),
            ),
        )
    }

    private fun command(message: String = "hello"): SendNotificationCommand {
        return SendNotificationCommand(
            notificationId = NotificationId.newId(),
            channel = NotificationChannel.SLACK,
            address = "https://hooks.slack.test/services/test",
            message = message,
            idempotencyKey = "idempotency-key",
        )
    }

    private class CapturingExchangeFunction(
        private val status: HttpStatus,
        private val headers: Map<String, String> = emptyMap(),
    ) : ExchangeFunction {

        lateinit var request: ClientRequest

        override fun exchange(request: ClientRequest): Mono<ClientResponse> {
            this.request = request

            val responseBuilder = ClientResponse.create(status)
            headers.forEach { (name, value) -> responseBuilder.header(name, value) }
            return Mono.just(responseBuilder.build())
        }
    }
}
