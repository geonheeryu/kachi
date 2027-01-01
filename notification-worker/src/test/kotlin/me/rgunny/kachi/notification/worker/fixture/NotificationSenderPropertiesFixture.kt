package me.rgunny.kachi.notification.worker.fixture

import me.rgunny.kachi.notification.worker.config.NotificationSenderProperties
import java.time.Duration

/**
 * 실제 sender config로 WebClient와 sender를 만드는 테스트용 sender 설정 fixture.
 */
object NotificationSenderPropertiesFixture {

    /**
     * Slack·Discord·Telegram sender와 모든 채널의 mock sender를 켠 설정을 만드는 함수.
     *
     * @param telegramBaseUrl Telegram WebClient의 baseUrl
     * @param responseTimeout 세 sender에 같이 거는 응답 timeout
     * @param telegramBotToken Telegram 봇 토큰
     */
    fun senderProperties(
        telegramBaseUrl: String,
        responseTimeout: Duration = Duration.ofSeconds(5),
        telegramBotToken: String = TELEGRAM_BOT_TOKEN,
    ): NotificationSenderProperties {
        return NotificationSenderProperties(
            mock = NotificationSenderProperties.Mock(
                enabled = true,
                channels = listOf("SLACK", "DISCORD", "TELEGRAM", "SMS", "KAKAO", "EMAIL"),
                mode = "SUCCESS",
            ),
            slack = NotificationSenderProperties.Slack(
                enabled = true,
                connectTimeout = CONNECT_TIMEOUT,
                responseTimeout = responseTimeout,
                readTimeout = READ_WRITE_TIMEOUT,
                writeTimeout = READ_WRITE_TIMEOUT,
                maxInMemorySize = MAX_IN_MEMORY_SIZE,
            ),
            discord = NotificationSenderProperties.Discord(
                enabled = true,
                connectTimeout = CONNECT_TIMEOUT,
                responseTimeout = responseTimeout,
                readTimeout = READ_WRITE_TIMEOUT,
                writeTimeout = READ_WRITE_TIMEOUT,
                maxInMemorySize = MAX_IN_MEMORY_SIZE,
            ),
            telegram = NotificationSenderProperties.Telegram(
                enabled = true,
                baseUrl = telegramBaseUrl,
                botToken = telegramBotToken,
                sendMessagePath = "/sendMessage",
                connectTimeout = CONNECT_TIMEOUT,
                responseTimeout = responseTimeout,
                readTimeout = READ_WRITE_TIMEOUT,
                writeTimeout = READ_WRITE_TIMEOUT,
                maxInMemorySize = MAX_IN_MEMORY_SIZE,
            ),
        )
    }

    private const val TELEGRAM_BOT_TOKEN = "telegram-token"
    private val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(2)
    private val READ_WRITE_TIMEOUT: Duration = Duration.ofSeconds(5)
    private const val MAX_IN_MEMORY_SIZE = 256 * 1024
}
