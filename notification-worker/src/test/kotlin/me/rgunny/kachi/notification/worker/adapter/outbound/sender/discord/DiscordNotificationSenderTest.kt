package me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord

import io.netty.channel.ConnectTimeoutException
import io.netty.handler.timeout.ReadTimeoutException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationCommand
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.retry.FailureCategory
import me.rgunny.kachi.notification.domain.retry.FailureSource
import me.rgunny.kachi.notification.domain.retry.RetryFailureCode
import me.rgunny.kachi.notification.worker.support.failingExchangeFunction
import me.rgunny.kachi.notification.worker.support.requestNotSentException
import me.rgunny.kachi.notification.worker.support.sentBody
import me.rgunny.kachi.notification.worker.support.webClientRequestException
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFunction
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.net.ConnectException
import java.net.SocketException
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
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
    @DisplayName("본문에 mention이 있어도 알림을 받는 사람이 없다")
    fun mentionNobody() = runBlocking {
        val exchange = CapturingExchangeFunction(HttpStatus.NO_CONTENT)

        senderOf(exchange).send(command(message = "@everyone"))

        assertEquals("""{"content":"\\@everyone","allowed_mentions":{"parse":[]}}""", exchange.request.sentBody())
    }

    @Test
    @DisplayName("상한을 넘는 본문은 잘라서 보내고 로그에는 알림 식별자와 길이만 남긴다")
    fun warnTruncatedMessage(output: CapturedOutput) = runBlocking {
        val exchange = CapturingExchangeFunction(HttpStatus.NO_CONTENT)
        val command = command(address = ADDRESS_MARKER, message = "가".repeat(2001))

        val result = senderOf(exchange).send(command)

        assertIs<SendNotificationResult.Success>(result)
        assertContains(exchange.request.sentBody(), "가 …")
        assertContains(output.out, "discord message truncated notificationId=${command.notificationId} length=2001 max=2000")
        assertFalse(output.out.contains("가가"))
        assertFalse(output.out.contains(ADDRESS_MARKER))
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

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = [HttpHeaders.RETRY_AFTER, "X-RateLimit-Reset-After"])
    @DisplayName("429 응답의 rate limit header가 음수이면 retry-after 없는 rate limit으로 분류한다")
    fun rateLimitedWithoutRetryAfterForNegativeHeader(headerName: String) = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.TOO_MANY_REQUESTS,
                headers = mapOf(headerName to "-1"),
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.RateLimited>(result).failure
        assertEquals(RetryFailureCode.VENDOR_RATE_LIMITED.code, failure.code)
        assertEquals(429, failure.statusCode)
        assertNull(failure.retryAfterMillis)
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
    @DisplayName("rate limit header가 없는 429의 text/html 본문은 retry-after 없는 rate limit으로 분류한다")
    fun rateLimitedByUnreadableBody() = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.TOO_MANY_REQUESTS,
                contentType = MediaType.TEXT_HTML_VALUE,
                body = "<html>too many requests</html>",
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.RateLimited>(result).failure
        assertEquals(RetryFailureCode.VENDOR_RATE_LIMITED.code, failure.code)
        assertEquals(429, failure.statusCode)
        assertNull(failure.retryAfterMillis)
    }

    @Test
    @DisplayName("429 본문의 retry_after가 millis로 담을 수 없는 값이면 retry-after 없는 rate limit으로 분류한다")
    fun rateLimitedByOverflowingRetryAfter() = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.TOO_MANY_REQUESTS,
                contentType = MediaType.APPLICATION_JSON_VALUE,
                body = """{"retry_after":1e19}""",
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.RateLimited>(result).failure
        assertEquals(RetryFailureCode.VENDOR_RATE_LIMITED.code, failure.code)
        assertEquals(429, failure.statusCode)
        assertNull(failure.retryAfterMillis)
    }

    @ParameterizedTest(name = "status={0}")
    @ValueSource(ints = [500, 502, 503, 520])
    @DisplayName("504와 524를 뺀 5xx 응답은 표준에 없는 status까지 transient failure로 분류한다")
    fun transientFailureFor5xx(statusCode: Int) = runBlocking {
        val sender = senderOf(CapturingExchangeFunction(HttpStatusCode.valueOf(statusCode)))

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertEquals(RetryFailureCode.VENDOR_TRANSIENT_ERROR.code, failure.code)
        assertEquals(statusCode, failure.statusCode)
    }

    @ParameterizedTest(name = "status={0}")
    @ValueSource(ints = [504, 524])
    @DisplayName("504와 524 응답은 결과 불명으로 분류한다")
    fun outcomeUnknownForGatewayTimeout(statusCode: Int) = runBlocking {
        val sender = senderOf(CapturingExchangeFunction(HttpStatusCode.valueOf(statusCode)))

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.OutcomeUnknown>(result).failure
        assertEquals(RetryFailureCode.VENDOR_OUTCOME_UNKNOWN.code, failure.code)
        assertEquals(statusCode, failure.statusCode)
    }

    @Test
    @DisplayName("message가 비어 있으면 요청하지 않고 permanent validation failure로 분류한다")
    fun blankMessage() = runBlocking {
        val exchangeFunction = CapturingExchangeFunction(HttpStatus.OK)

        val result = senderOf(exchangeFunction).send(command(message = " "))

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("DISCORD_BLANK_MESSAGE", failure.code)
        assertEquals(FailureCategory.VALIDATION_ERROR, failure.category)
        assertFalse(exchangeFunction.requested)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["https://discord.test/address-marker/{id}", "discord.test/address-marker", "ftp://discord.test/address-marker", "https://", "https://discord.test:port/address-marker"])
    @DisplayName("http 주소로 해석하지 못한 webhook 주소는 요청하지 않고 영구 실패로 분류하며 실패 메시지와 로그에 주소를 남기지 않는다")
    fun permanentFailureForInvalidAddress(address: String, output: CapturedOutput) = runBlocking {
        val exchangeFunction = CapturingExchangeFunction(HttpStatus.OK)

        val result = senderOf(exchangeFunction).send(command(address = address))

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals(RetryFailureCode.INVALID_RECIPIENT.code, failure.code)
        assertEquals("discord webhook address is not a valid http url", failure.message)
        assertFalse(exchangeFunction.requested)
        assertFalse(output.out.contains("address-marker"))
    }

    @ParameterizedTest(name = "status={0}")
    @ValueSource(ints = [400, 404])
    @DisplayName("401·403을 뺀 4xx 응답은 permanent validation failure로 분류한다")
    fun permanentFailureFor4xx(statusCode: Int) = runBlocking {
        val sender = senderOf(CapturingExchangeFunction(HttpStatusCode.valueOf(statusCode)))

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals(statusCode, failure.statusCode)
        assertEquals(FailureCategory.VALIDATION_ERROR, failure.category)
    }

    @Test
    @DisplayName("text/html 본문의 502 응답은 status로 transient failure로 분류한다")
    fun transientFailureForHtml502() = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.BAD_GATEWAY,
                contentType = MediaType.TEXT_HTML_VALUE,
                body = "<html>bad gateway</html>",
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertEquals(502, failure.statusCode)
        assertFalse(failure.message.contains("<html>"))
    }

    @Test
    @DisplayName("요청 쓰기 전의 연결 거부는 Discord 요청 실패 코드의 transient failure로 분류한다")
    fun transientFailureForConnectionRefused() = runBlocking {
        val sender = senderOf(failingExchangeFunction(requestNotSentException(ConnectException("Connection refused"), ADDRESS)))

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertEquals("DISCORD_WEBHOOK_REQUEST_FAILED", failure.code)
        assertEquals(FailureSource.NETWORK, failure.source)
        assertEquals(FailureCategory.TRANSIENT_ERROR, failure.category)
    }

    @Test
    @DisplayName("요청 쓰기 전의 연결 timeout은 VENDOR_TIMEOUT transient failure로 분류한다")
    fun transientFailureForConnectTimeout() = runBlocking {
        val sender = senderOf(
            failingExchangeFunction(requestNotSentException(ConnectTimeoutException("connection timed out"), ADDRESS))
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertEquals(RetryFailureCode.VENDOR_TIMEOUT.code, failure.code)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("outcomeUnknownExceptions")
    @DisplayName("응답 timeout, 연결 reset, 요청 쓰기 전 표시가 없는 연결 거부, 예상 밖 예외는 결과 불명으로 분류한다")
    fun outcomeUnknownForRequestException(name: String, exception: Exception) = runBlocking {
        val sender = senderOf(failingExchangeFunction(exception))

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.OutcomeUnknown>(result).failure
        assertEquals(RetryFailureCode.VENDOR_OUTCOME_UNKNOWN.code, failure.code)
    }

    @Test
    @DisplayName("요청 예외의 실패 메시지와 로그에는 예외 클래스 이름만 싣고 예외 message의 주소를 싣지 않는다")
    fun failureWithoutExceptionMessage(output: CapturedOutput) = runBlocking {
        val notSent = senderOf(
            failingExchangeFunction(
                requestNotSentException(ConnectException("Connection refused: $ADDRESS_MARKER"), ADDRESS_MARKER)
            )
        ).send(command())
        val outcomeUnknown = senderOf(
            failingExchangeFunction(
                webClientRequestException(SocketException("Connection reset: $ADDRESS_MARKER"), ADDRESS_MARKER)
            )
        ).send(command())
        val unexpected = senderOf(
            failingExchangeFunction(IllegalStateException("unexpected response from $ADDRESS_MARKER"))
        ).send(command())

        val notSentMessage = assertIs<SendNotificationResult.TransientFailure>(notSent).failure.message
        val outcomeUnknownMessage = assertIs<SendNotificationResult.OutcomeUnknown>(outcomeUnknown).failure.message
        val unexpectedMessage = assertIs<SendNotificationResult.OutcomeUnknown>(unexpected).failure.message
        assertFalse(notSentMessage.contains(ADDRESS_MARKER))
        assertFalse(outcomeUnknownMessage.contains(ADDRESS_MARKER))
        assertFalse(unexpectedMessage.contains(ADDRESS_MARKER))
        assertEquals("discord webhook request failed. exception=WebClientRequestException<-RequestNotSentException<-ConnectException", notSentMessage)
        assertEquals("discord webhook outcome unknown. exception=WebClientRequestException<-SocketException", outcomeUnknownMessage)
        assertContains(unexpectedMessage, "exception=IllegalStateException")
        assertContains(output.out, outcomeUnknownMessage)
        assertContains(output.out, unexpectedMessage)
        assertFalse(output.out.contains(ADDRESS_MARKER))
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

    private fun command(
        address: String = ADDRESS,
        message: String = "hello",
    ): SendNotificationCommand {
        return SendNotificationCommand(
            notificationId = NotificationId.newId(),
            channel = NotificationChannel.DISCORD,
            address = address,
            message = message,
            idempotencyKey = "idempotency-key",
        )
    }

    private class CapturingExchangeFunction(
        private val status: HttpStatusCode,
        private val headers: Map<String, String> = emptyMap(),
        private val body: String = "",
        private val contentType: String = MediaType.APPLICATION_JSON_VALUE,
    ) : ExchangeFunction {

        lateinit var request: ClientRequest
        val requested: Boolean
            get() = ::request.isInitialized

        override fun exchange(request: ClientRequest): Mono<ClientResponse> {
            this.request = request

            val responseBuilder = ClientResponse.create(status)
            headers.forEach { (name, value) -> responseBuilder.header(name, value) }
            if (body.isNotBlank()) {
                responseBuilder.header(HttpHeaders.CONTENT_TYPE, contentType)
            }
            return Mono.just(responseBuilder.body(body).build())
        }
    }

    companion object {
        private const val ADDRESS = "https://discord.test/api/webhooks/test"
        private const val ADDRESS_MARKER = "https://discord.test/api/webhooks/address-marker"

        @JvmStatic
        fun outcomeUnknownExceptions(): List<Arguments> {
            return listOf(
                Arguments.of("응답 timeout", webClientRequestException(ReadTimeoutException.INSTANCE, ADDRESS)),
                Arguments.of("연결 reset", webClientRequestException(SocketException("Connection reset"), ADDRESS)),
                Arguments.of("표시 없는 연결 거부", webClientRequestException(ConnectException("Connection refused"), ADDRESS)),
                Arguments.of("예상 밖 예외", IllegalStateException("unexpected")),
            )
        }
    }
}
