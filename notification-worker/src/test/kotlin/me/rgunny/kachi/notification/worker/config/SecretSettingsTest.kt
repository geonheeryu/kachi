package me.rgunny.kachi.notification.worker.config

import kotlin.test.assertFalse
import me.rgunny.kachi.notification.worker.fixture.NotificationSenderPropertiesFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("비밀 값을 담은 설정의 문자열")
class SecretSettingsTest {

    @Test
    @DisplayName("Telegram 봇 토큰이 Telegram 설정과 전체 설정에 나오지 않는다")
    fun hideTelegramBotToken() {
        val properties = NotificationSenderPropertiesFixture.senderProperties(
            telegramBaseUrl = "https://api.telegram.org",
            telegramBotToken = SECRET,
        )

        assertFalse(properties.telegram.toString().contains(SECRET))
        assertFalse(properties.toString().contains(SECRET))
    }

    private companion object {
        const val SECRET = "secret-value"
    }
}
