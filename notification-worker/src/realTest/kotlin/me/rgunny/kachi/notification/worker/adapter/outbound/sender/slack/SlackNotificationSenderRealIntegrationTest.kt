package me.rgunny.kachi.notification.worker.adapter.outbound.sender.slack

import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationCommand
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.worker.config.NotificationSenderProperties
import me.rgunny.kachi.notification.worker.config.NotificationSenderProperties.Discord
import me.rgunny.kachi.notification.worker.config.NotificationSenderProperties.Mock
import me.rgunny.kachi.notification.worker.config.NotificationSenderProperties.Slack
import me.rgunny.kachi.notification.worker.config.NotificationSenderProperties.Telegram
import me.rgunny.kachi.notification.worker.config.SlackNotificationSenderConfig
import me.rgunny.kachi.notification.worker.support.TestSecretEnvironment
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.test.assertIs

@DisplayName("SlackNotificationSender 실제 webhook 통합 테스트")
class SlackNotificationSenderRealIntegrationTest {

    @Test
    @DisplayName("실제 Slack incoming webhook으로 테스트 메시지를 전송한다")
    fun sendRealWebhook() {
        val configuredWebhookUrl = requireNotNull(TestSecretEnvironment.value(WEBHOOK_URL_ENV)) { "$WEBHOOK_URL_ENV is not configured" }

        runBlocking {
            val config = SlackNotificationSenderConfig()
            val properties = properties()
            val sender = config.slackNotificationSender(
                webClient = config.slackWebClient(properties),
            )

            val result = sender.send(
                SendNotificationCommand(
                notificationId = NotificationId.newId(),
                channel = NotificationChannel.SLACK,
                address = configuredWebhookUrl,
                message = "[${currentTimestamp()}] [notification-worker] [slack-webhook-test] SlackNotificationSender real integration test",
                idempotencyKey = "slack-real-integration-test",
                )
            )

            assertIs<SendNotificationResult.Success>(result)
        }
    }

    private companion object {
        const val WEBHOOK_URL_ENV = "KACHI_NOTIFICATION_SLACK_WEBHOOK_URL"
        val SEOUL_ZONE: ZoneId = ZoneId.of("Asia/Seoul")
        val MESSAGE_TIMESTAMP_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        fun properties(): NotificationSenderProperties {
            return NotificationSenderProperties(
                mock = Mock(
                    enabled = true,
                    channels = listOf("SLACK", "DISCORD", "TELEGRAM", "SMS", "KAKAO", "EMAIL"),
                    mode = "SUCCESS",
                ),
                slack = Slack(
                    enabled = true,
                    connectTimeout = Duration.ofSeconds(2),
                    responseTimeout = Duration.ofSeconds(5),
                    readTimeout = Duration.ofSeconds(5),
                    writeTimeout = Duration.ofSeconds(5),
                    maxInMemorySize = 256 * 1024,
                ),
                discord = Discord(
                    enabled = false,
                    connectTimeout = Duration.ofSeconds(2),
                    responseTimeout = Duration.ofSeconds(5),
                    readTimeout = Duration.ofSeconds(5),
                    writeTimeout = Duration.ofSeconds(5),
                    maxInMemorySize = 256 * 1024,
                ),
                telegram = Telegram(
                    enabled = false,
                    baseUrl = "https://api.telegram.test",
                    botToken = null,
                    sendMessagePath = "/sendMessage",
                    connectTimeout = Duration.ofSeconds(2),
                    responseTimeout = Duration.ofSeconds(5),
                    readTimeout = Duration.ofSeconds(5),
                    writeTimeout = Duration.ofSeconds(5),
                    maxInMemorySize = 256 * 1024,
                ),
            )
        }

        fun currentTimestamp(): String {
            return ZonedDateTime.now(SEOUL_ZONE).format(MESSAGE_TIMESTAMP_FORMATTER)
        }
    }
}
