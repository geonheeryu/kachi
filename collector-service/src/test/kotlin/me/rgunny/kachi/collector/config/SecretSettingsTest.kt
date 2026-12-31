package me.rgunny.kachi.collector.config

import java.time.Duration
import kotlin.test.assertFalse
import me.rgunny.kachi.collector.adapter.outbound.news.finnhub.FinnhubNewsSettings
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("비밀 값을 담은 설정의 문자열")
class SecretSettingsTest {

    @Test
    @DisplayName("Naver의 client secret이 나오지 않는다")
    fun hideNaverClientSecret() {
        val properties = CollectorTestFixture.naverNewsProperties(clientSecret = SECRET)

        assertFalse(properties.toString().contains(SECRET))
    }

    @Test
    @DisplayName("Finnhub의 API 키가 나오지 않는다")
    fun hideFinnhubApiKey() {
        val timeout = Duration.ofSeconds(5)
        val properties = FinnhubNewsProperties(
            enabled = true,
            baseUrl = "https://finnhub.io",
            companyNewsPath = "/api/v1/company-news",
            apiKey = SECRET,
            lookbackDays = 7,
            connectTimeout = timeout,
            responseTimeout = timeout,
            readTimeout = timeout,
            writeTimeout = timeout,
            maxInMemorySize = 512 * 1024,
        )
        val settings = FinnhubNewsSettings(companyNewsPath = "/api/v1/company-news", apiKey = SECRET, lookbackDays = 7)

        assertFalse(properties.toString().contains(SECRET))
        assertFalse(settings.toString().contains(SECRET))
    }

    private companion object {
        const val SECRET = "secret-value"
    }
}
