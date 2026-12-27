package me.rgunny.kachi.collector.config

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import java.time.Duration
import kotlin.test.assertFailsWith

@DisplayName("NaverNewsConfig")
class NaverNewsConfigTest {

    @Test
    @DisplayName("제외 언론사 코드는 숫자 3자리여야 한다")
    fun rejectMalformedPressCodes() {
        listOf("77", "0077", "07a").forEach { code ->
            assertFailsWith<IllegalArgumentException> { NaverNewsConfig().naverNewsWebClient(properties(listOf("077", code))) }
        }
    }

    @Test
    @DisplayName("빈 목록과 숫자 3자리 코드 목록을 받는다")
    fun acceptEmptyAndWellFormedPressCodes() {
        assertDoesNotThrow { NaverNewsConfig().naverNewsWebClient(properties(emptyList())) }
        assertDoesNotThrow { NaverNewsConfig().naverNewsWebClient(properties(listOf("077", "091"))) }
    }

    private fun properties(excludedPressCodes: List<String>): NaverNewsProperties {
        return NaverNewsProperties(
            enabled = true,
            baseUrl = "https://openapi.naver.com",
            newsSearchPath = "/v1/search/news.json",
            clientId = "client-id",
            clientSecret = "client-secret",
            display = 100,
            start = 1,
            sort = "date",
            connectTimeout = Duration.ofSeconds(2),
            responseTimeout = Duration.ofSeconds(5),
            readTimeout = Duration.ofSeconds(5),
            writeTimeout = Duration.ofSeconds(5),
            maxInMemorySize = 512 * 1024,
            excludedPressCodes = excludedPressCodes,
        )
    }
}
