package me.rgunny.kachi.collector.adapter.outbound.news.finnhub

import kotlin.test.assertFalse
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("FinnhubNewsSettings")
class FinnhubNewsSettingsTest {

    @Test
    @DisplayName("문자열에 API 키가 나오지 않는다")
    fun hideApiKey() {
        val settings = CollectorTestFixture.finnhubNewsSettings(apiKey = "secret-value")

        assertFalse(settings.toString().contains("secret-value"))
    }
}
