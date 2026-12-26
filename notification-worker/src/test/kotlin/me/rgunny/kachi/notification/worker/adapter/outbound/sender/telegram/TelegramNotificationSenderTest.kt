package me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram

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

@DisplayName("TelegramNotificationSender")
@ExtendWith(OutputCaptureExtension::class)
class TelegramNotificationSenderTest {

    @Test
    @DisplayName("TELEGRAM 채널만 지원한다")
    fun supportsTelegramOnly() {
        val sender = senderOf(HttpStatus.OK, OK_BODY)

        assertTrue(sender.supports(NotificationChannel.TELEGRAM))
        assertFalse(sender.supports(NotificationChannel.EMAIL))
    }

    @Test
    @DisplayName("2xx 응답이고 body ok=true이면 성공으로 분류한다")
    fun success() = runBlocking {
        val exchange = CapturingExchangeFunction(HttpStatus.OK, OK_BODY)
        val sender = senderOf(exchange)

        val result = sender.send(command())

        assertIs<SendNotificationResult.Success>(result)
        assertEquals("https://api.telegram.test/bottelegram-bot-token/sendMessage", exchange.request.url().toString())
    }

    @Test
    @DisplayName("429 응답은 body parameters.retry_after를 millis로 변환해 rate limit 실패로 분류한다")
    fun rateLimited() = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.TOO_MANY_REQUESTS,
                body = """{"ok":false,"error_code":429,"description":"Too Many Requests","parameters":{"retry_after":7}}""",
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.RateLimited>(result).failure
        assertEquals(RetryFailureCode.VENDOR_RATE_LIMITED.code, failure.code)
        assertEquals(429, failure.statusCode)
        assertEquals(7_000, failure.retryAfterMillis)
    }

    @Test
    @DisplayName("millis로 바꿀 수 없을 만큼 큰 retry_after는 값 없는 rate limit 실패로 분류한다")
    fun rateLimitedWithOverflowingRetryAfter() = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.TOO_MANY_REQUESTS,
                body = """{"ok":false,"error_code":429,"parameters":{"retry_after":${Long.MAX_VALUE / 1000 + 1}}}""",
            )
        )

        val result = sender.send(command())

        assertNull(assertIs<SendNotificationResult.RateLimited>(result).failure.retryAfterMillis)
    }

    @Test
    @DisplayName("5xx 응답은 transient failure로 분류한다")
    fun transientFailure() = runBlocking {
        val sender = senderOf(
            HttpStatus.INTERNAL_SERVER_ERROR,
            """{"ok":false,"error_code":500,"description":"Internal Server Error"}""",
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertEquals(RetryFailureCode.VENDOR_TRANSIENT_ERROR.code, failure.code)
        assertEquals(500, failure.statusCode)
    }

    @Test
    @DisplayName("일반 4xx 응답은 permanent validation failure로 분류한다")
    fun permanentFailure() = runBlocking {
        val sender = senderOf(
            HttpStatus.BAD_REQUEST,
            """{"ok":false,"error_code":400,"description":"Bad Request: chat not found"}""",
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("TELEGRAM_SEND_MESSAGE_PERMANENT_ERROR", failure.code)
        assertEquals(400, failure.statusCode)
        assertEquals(FailureCategory.VALIDATION_ERROR, failure.category)
    }

    @Test
    @DisplayName("401/403 응답은 permanent authorization failure로 분류한다")
    fun authorizationFailure() = runBlocking {
        val sender = senderOf(
            HttpStatus.UNAUTHORIZED,
            """{"ok":false,"error_code":401,"description":"Unauthorized"}""",
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("TELEGRAM_SEND_MESSAGE_PERMANENT_ERROR", failure.code)
        assertEquals(401, failure.statusCode)
        assertEquals(FailureCategory.AUTHORIZATION_ERROR, failure.category)
    }

    @Test
    @DisplayName("수신 주소가 비어 있으면 vendor 호출 없이 permanent validation failure로 분류한다")
    fun blankRecipient() = runBlocking {
        val sender = senderOf(HttpStatus.OK, OK_BODY)

        val result = sender.send(command(address = ""))

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("TELEGRAM_INVALID_RECIPIENT", failure.code)
        assertEquals(FailureCategory.VALIDATION_ERROR, failure.category)
    }

    @Test
    @DisplayName("message가 비어 있으면 permanent validation failure로 분류한다")
    fun blankMessage() = runBlocking {
        val sender = senderOf(HttpStatus.OK, OK_BODY)

        val result = sender.send(command(message = " "))

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("TELEGRAM_BLANK_MESSAGE", failure.code)
        assertEquals(FailureCategory.VALIDATION_ERROR, failure.category)
    }

    @Test
    @DisplayName("message가 Telegram text 길이 제한을 넘으면 permanent validation failure로 분류한다")
    fun messageTooLong() = runBlocking {
        val sender = senderOf(HttpStatus.OK, OK_BODY)

        val result = sender.send(command(message = "a".repeat(4097)))

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("TELEGRAM_MESSAGE_TOO_LONG", failure.code)
        assertEquals(FailureCategory.VALIDATION_ERROR, failure.category)
    }

    @Test
    @DisplayName("2xx 응답이고 body가 ok=false를 명시하면 permanent failure로 분류한다")
    fun permanentFailureForExplicitNotOk() = runBlocking {
        val sender = senderOf(
            HttpStatus.OK,
            """{"ok":false,"error_code":400,"description":"Bad Request: message text is empty"}""",
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("TELEGRAM_SEND_MESSAGE_PERMANENT_ERROR", failure.code)
        assertEquals(200, failure.statusCode)
    }

    @Test
    @DisplayName("2xx 응답인데 body가 비어 있으면 ok를 확인할 수 없어 결과 불명으로 분류한다")
    fun outcomeUnknownForEmptyBody() = runBlocking {
        val sender = senderOf(HttpStatus.OK, "")

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.OutcomeUnknown>(result).failure
        assertEquals(RetryFailureCode.VENDOR_OUTCOME_UNKNOWN.code, failure.code)
        assertEquals(200, failure.statusCode)
    }

    @Test
    @DisplayName("2xx 응답인데 body를 읽지 못하면 ok를 확인할 수 없어 결과 불명으로 분류한다")
    fun outcomeUnknownForUnreadableBody() = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.OK,
                body = "<html>ok</html>",
                contentType = MediaType.TEXT_HTML_VALUE,
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.OutcomeUnknown>(result).failure
        assertEquals(RetryFailureCode.VENDOR_OUTCOME_UNKNOWN.code, failure.code)
        assertFalse(failure.message.contains("<html>"))
    }

    @Test
    @DisplayName("2xx 응답인데 body에 ok 필드가 없으면 ok를 확인할 수 없어 결과 불명으로 분류한다")
    fun outcomeUnknownForMissingOk() = runBlocking {
        val sender = senderOf(HttpStatus.OK, "{}")

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.OutcomeUnknown>(result).failure
        assertEquals(RetryFailureCode.VENDOR_OUTCOME_UNKNOWN.code, failure.code)
        assertEquals(200, failure.statusCode)
    }

    @Test
    @DisplayName("ok 필드가 없는 400 응답은 status로 permanent failure로 분류한다")
    fun permanentFailureFor400WithoutOk() = runBlocking {
        val sender = senderOf(HttpStatus.BAD_REQUEST, "{}")

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals("TELEGRAM_SEND_MESSAGE_PERMANENT_ERROR", failure.code)
        assertEquals(400, failure.statusCode)
        assertEquals(FailureCategory.VALIDATION_ERROR, failure.category)
    }

    @Test
    @DisplayName("ok 필드가 없는 502 응답은 status로 transient failure로 분류한다")
    fun transientFailureFor502WithoutOk() = runBlocking {
        val sender = senderOf(HttpStatus.BAD_GATEWAY, "{}")

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertEquals(RetryFailureCode.VENDOR_TRANSIENT_ERROR.code, failure.code)
        assertEquals(502, failure.statusCode)
    }

    @ParameterizedTest(name = "status={0}")
    @ValueSource(ints = [500, 502, 503, 520])
    @DisplayName("504와 524를 뺀 5xx 응답은 표준에 없는 status까지 transient failure로 분류한다")
    fun transientFailureFor5xx(statusCode: Int) = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatusCode.valueOf(statusCode),
                body = """{"ok":false,"error_code":$statusCode,"description":"Server Error"}""",
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertEquals(RetryFailureCode.VENDOR_TRANSIENT_ERROR.code, failure.code)
        assertEquals(statusCode, failure.statusCode)
    }

    @ParameterizedTest(name = "status={0}")
    @ValueSource(ints = [504, 524])
    @DisplayName("504와 524 응답은 결과 불명으로 분류한다")
    fun outcomeUnknownForGatewayTimeout(statusCode: Int) = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatusCode.valueOf(statusCode),
                body = """{"ok":false,"error_code":$statusCode,"description":"Gateway Timeout"}""",
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.OutcomeUnknown>(result).failure
        assertEquals(RetryFailureCode.VENDOR_OUTCOME_UNKNOWN.code, failure.code)
        assertEquals(statusCode, failure.statusCode)
    }

    @ParameterizedTest(name = "status={0}")
    @ValueSource(ints = [400, 404])
    @DisplayName("401·403을 뺀 4xx 응답은 permanent validation failure로 분류한다")
    fun permanentFailureFor4xx(statusCode: Int) = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatusCode.valueOf(statusCode),
                body = """{"ok":false,"error_code":$statusCode,"description":"Bad Request"}""",
            )
        )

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
                body = "<html>bad gateway</html>",
                contentType = MediaType.TEXT_HTML_VALUE,
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertEquals(502, failure.statusCode)
        assertFalse(failure.message.contains("<html>"))
    }

    @Test
    @DisplayName("text/html 본문의 400 응답은 status로 permanent failure로 분류한다")
    fun permanentFailureForHtml400() = runBlocking {
        val sender = senderOf(
            CapturingExchangeFunction(
                status = HttpStatus.BAD_REQUEST,
                body = "<html>bad request</html>",
                contentType = MediaType.TEXT_HTML_VALUE,
            )
        )

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.PermanentFailure>(result).failure
        assertEquals(400, failure.statusCode)
        assertFalse(failure.message.contains("<html>"))
    }

    @Test
    @DisplayName("요청 쓰기 전의 연결 거부는 Telegram 요청 실패 코드의 transient failure로 분류한다")
    fun transientFailureForConnectionRefused() = runBlocking {
        val sender = senderOf(failingExchangeFunction(requestNotSentException(ConnectException("Connection refused"), REQUEST_URI)))

        val result = sender.send(command())

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertEquals("TELEGRAM_SEND_MESSAGE_REQUEST_FAILED", failure.code)
        assertEquals(FailureSource.NETWORK, failure.source)
        assertEquals(FailureCategory.TRANSIENT_ERROR, failure.category)
    }

    @Test
    @DisplayName("요청 쓰기 전의 연결 timeout은 VENDOR_TIMEOUT transient failure로 분류한다")
    fun transientFailureForConnectTimeout() = runBlocking {
        val sender = senderOf(
            failingExchangeFunction(requestNotSentException(ConnectTimeoutException("connection timed out"), REQUEST_URI))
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
    @DisplayName("요청 예외의 실패 메시지와 로그에는 예외 클래스 이름만 싣고 예외 message의 bot token과 chat id를 싣지 않는다")
    fun failureWithoutExceptionMessage(output: CapturedOutput) = runBlocking {
        val leakingMessage = "$REQUEST_URI chat_id=$CHAT_ID"
        val notSent = senderOf(
            failingExchangeFunction(requestNotSentException(ConnectException("Connection refused: $leakingMessage"), REQUEST_URI))
        ).send(command())
        val outcomeUnknown = senderOf(
            failingExchangeFunction(webClientRequestException(SocketException("Connection reset: $leakingMessage"), REQUEST_URI))
        ).send(command())
        val unexpected = senderOf(
            failingExchangeFunction(IllegalStateException("unexpected response from $leakingMessage"))
        ).send(command())

        val notSentMessage = assertIs<SendNotificationResult.TransientFailure>(notSent).failure.message
        val outcomeUnknownMessage = assertIs<SendNotificationResult.OutcomeUnknown>(outcomeUnknown).failure.message
        val unexpectedMessage = assertIs<SendNotificationResult.OutcomeUnknown>(unexpected).failure.message
        listOf(notSentMessage, outcomeUnknownMessage, unexpectedMessage).forEach { message ->
            assertFalse(message.contains(BOT_TOKEN))
            assertFalse(message.contains(CHAT_ID))
        }
        assertEquals("telegram sendMessage request failed. exception=WebClientRequestException<-RequestNotSentException<-ConnectException", notSentMessage)
        assertEquals("telegram sendMessage outcome unknown. exception=WebClientRequestException<-SocketException", outcomeUnknownMessage)
        assertContains(unexpectedMessage, "exception=IllegalStateException")
        assertContains(output.out, outcomeUnknownMessage)
        assertContains(output.out, unexpectedMessage)
        assertFalse(output.out.contains(BOT_TOKEN))
    }

    private fun senderOf(status: HttpStatus, body: String): TelegramNotificationSender {
        return senderOf(CapturingExchangeFunction(status, body))
    }

    private fun senderOf(exchangeFunction: ExchangeFunction): TelegramNotificationSender {
        return TelegramNotificationSender(
            client = TelegramSendMessageClient(
                webClient = WebClient.builder()
                    .baseUrl("https://api.telegram.test")
                    .exchangeFunction(exchangeFunction)
                    .build(),
                botToken = BOT_TOKEN,
                sendMessagePath = "/sendMessage",
            ),
        )
    }

    private fun command(
        address: String = CHAT_ID,
        message: String = "hello",
    ): SendNotificationCommand {
        return SendNotificationCommand(
            notificationId = NotificationId.newId(),
            channel = NotificationChannel.TELEGRAM,
            address = address,
            message = message,
            idempotencyKey = "idempotency-key",
        )
    }

    private class CapturingExchangeFunction(
        private val status: HttpStatusCode,
        private val body: String,
        private val contentType: String = MediaType.APPLICATION_JSON_VALUE,
    ) : ExchangeFunction {

        lateinit var request: ClientRequest

        override fun exchange(request: ClientRequest): Mono<ClientResponse> {
            this.request = request

            return Mono.just(
                ClientResponse.create(status)
                    .header(HttpHeaders.CONTENT_TYPE, contentType)
                    .body(body)
                    .build()
            )
        }
    }

    companion object {
        private const val OK_BODY = """{"ok":true,"result":{"message_id":1}}"""
        private const val BOT_TOKEN = "telegram-bot-token"
        private const val CHAT_ID = "123456789"
        private const val REQUEST_URI = "https://api.telegram.test/bot$BOT_TOKEN/sendMessage"

        @JvmStatic
        fun outcomeUnknownExceptions(): List<Arguments> {
            return listOf(
                Arguments.of("응답 timeout", webClientRequestException(ReadTimeoutException.INSTANCE, REQUEST_URI)),
                Arguments.of("연결 reset", webClientRequestException(SocketException("Connection reset"), REQUEST_URI)),
                Arguments.of("표시 없는 연결 거부", webClientRequestException(ConnectException("Connection refused"), REQUEST_URI)),
                Arguments.of("예상 밖 예외", IllegalStateException("unexpected")),
            )
        }
    }
}
