package me.rgunny.kachi.notification.worker.adapter.outbound.sender

import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.outbound.sender.NotificationSender
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationCommand
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.retry.RetryFailureCode
import me.rgunny.kachi.notification.worker.config.DiscordNotificationSenderConfig
import me.rgunny.kachi.notification.worker.config.SlackNotificationSenderConfig
import me.rgunny.kachi.notification.worker.config.TelegramNotificationSenderConfig
import me.rgunny.kachi.notification.worker.fixture.NotificationSenderPropertiesFixture
import me.rgunny.kachi.notification.worker.support.ClosingSocketServer
import me.rgunny.kachi.notification.worker.support.RequestDroppingServer
import me.rgunny.kachi.notification.worker.support.UnresponsiveSocketServer
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * sender config의 `@Bean` 메서드로 만든 WebClient와 sender로 로컬 소켓 서버에 보내는 vendor sender 테스트.
 *
 * 예외 타입이 아니라 sender 결과만 단언한다.
 */
@DisplayName("vendor sender 로컬 소켓")
class VendorNotificationSenderSocketTest {

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = NotificationChannel::class, names = ["SLACK", "DISCORD", "TELEGRAM"])
    @DisplayName("닫힌 로컬 포트로 보내면 일시 실패다")
    fun transientFailureForClosedPort(channel: NotificationChannel) = runBlocking {
        val baseUrl = "http://$LOOPBACK_HOST:${closedPort()}"

        val result = senderOf(channel, baseUrl).send(command(channel, baseUrl))

        val failure = assertIs<SendNotificationResult.TransientFailure>(result).failure
        assertFalse(failure.message.contains(baseUrl))
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = NotificationChannel::class, names = ["SLACK", "DISCORD", "TELEGRAM"])
    @DisplayName("연결을 받고 응답하지 않는 서버로 보내면 결과 불명이고 서버가 받은 연결은 하나다")
    fun outcomeUnknownWhenServerDoesNotRespond(channel: NotificationChannel) = runBlocking {
        UnresponsiveSocketServer().use { server ->
            val result = senderOf(channel, server.baseUrl).send(command(channel, server.baseUrl))

            val failure = assertIs<SendNotificationResult.OutcomeUnknown>(result).failure
            assertEquals(RetryFailureCode.VENDOR_OUTCOME_UNKNOWN.code, failure.code)
            assertFalse(failure.message.contains(server.baseUrl))
            assertEquals(1, server.acceptedConnections)
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = NotificationChannel::class, names = ["SLACK", "DISCORD", "TELEGRAM"])
    @DisplayName("요청을 받고 응답 없이 연결을 닫는 서버로 보내면 결과 불명이고 서버가 받은 요청은 하나다")
    fun outcomeUnknownWhenServerClosesAfterRequest(channel: NotificationChannel) = runBlocking {
        RequestDroppingServer().use { server ->
            val result = senderOf(channel, server.baseUrl).send(command(channel, server.baseUrl))

            assertIs<SendNotificationResult.OutcomeUnknown>(result)
            assertEquals(1, server.receivedRequests)
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = NotificationChannel::class, names = ["SLACK", "DISCORD", "TELEGRAM"])
    @DisplayName("앞선 발송의 연결을 다시 쓴 요청이 응답 없이 끊기면 결과 불명이고 그 요청은 한 번만 나간다")
    fun outcomeUnknownWhenReusedConnectionIsClosedAfterRequest(channel: NotificationChannel) = runBlocking {
        RequestDroppingServer(answeredPerConnection = 1).use { server ->
            val sender = senderOf(channel, server.baseUrl)

            // 연결의 첫 요청에는 답하므로 성공이 아닌 결과는 다시 쓴 연결의 것
            val results = mutableListOf<SendNotificationResult>()
            while (results.size < MAX_SENDS && results.lastOrNull().let { it == null || it is SendNotificationResult.Success }) {
                results += sender.send(command(channel, server.baseUrl))
            }

            assertTrue(results.size > 1)
            assertIs<SendNotificationResult.OutcomeUnknown>(results.last())
            assertEquals(results.size, server.receivedRequests)
        }
    }

    @Test
    @DisplayName("Slack: 연결을 받자마자 닫는 서버로 https 요청을 보내면 일시 실패다")
    fun slackTransientFailureWhenServerClosesBeforeTlsHandshake() = runBlocking {
        ClosingSocketServer().use { server ->
            val result = senderOf(NotificationChannel.SLACK, server.httpsBaseUrl)
                .send(command(NotificationChannel.SLACK, server.httpsBaseUrl))

            assertIs<SendNotificationResult.TransientFailure>(result)
            assertTrue(server.acceptedConnections >= 1)
        }
    }

    private fun senderOf(channel: NotificationChannel, baseUrl: String): NotificationSender {
        val properties = NotificationSenderPropertiesFixture.senderProperties(
            telegramBaseUrl = baseUrl,
            responseTimeout = RESPONSE_TIMEOUT,
        )
        return when (channel) {
            NotificationChannel.SLACK -> SlackNotificationSenderConfig().let { config ->
                config.slackNotificationSender(webClient = config.slackWebClient(properties))
            }
            NotificationChannel.DISCORD -> DiscordNotificationSenderConfig().let { config ->
                config.discordNotificationSender(webClient = config.discordWebClient(properties))
            }
            NotificationChannel.TELEGRAM -> TelegramNotificationSenderConfig().let { config ->
                config.telegramNotificationSender(
                    webClient = config.telegramWebClient(properties),
                    properties = properties,
                )
            }
            else -> error("unsupported channel: $channel")
        }
    }

    private fun command(channel: NotificationChannel, baseUrl: String): SendNotificationCommand {
        val address = when (channel) {
            NotificationChannel.SLACK -> "$baseUrl/services/test"
            NotificationChannel.DISCORD -> "$baseUrl/api/webhooks/test"
            else -> TELEGRAM_CHAT_ID
        }
        return SendNotificationCommand(
            notificationId = NotificationId.newId(),
            channel = channel,
            address = address,
            message = "hello",
            idempotencyKey = "idempotency-key",
        )
    }

    private fun closedPort(): Int {
        return ServerSocket(0, 1, InetAddress.getByName(LOOPBACK_HOST)).use { it.localPort }
    }

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
        const val MAX_SENDS = 20
        const val TELEGRAM_CHAT_ID = "123456789"
        val RESPONSE_TIMEOUT: Duration = Duration.ofMillis(500)
    }
}
