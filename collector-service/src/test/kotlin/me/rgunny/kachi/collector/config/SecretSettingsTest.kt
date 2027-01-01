package me.rgunny.kachi.collector.config

import kotlin.test.assertFalse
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
        val properties = CollectorTestFixture.finnhubNewsProperties(apiKey = SECRET)

        assertFalse(properties.toString().contains(SECRET))
    }

    private companion object {
        const val SECRET = "secret-value"
    }
}
