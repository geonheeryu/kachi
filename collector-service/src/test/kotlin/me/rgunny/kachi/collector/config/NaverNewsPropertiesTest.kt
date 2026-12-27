package me.rgunny.kachi.collector.config

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Naver News provider 설정의 언론사 코드 검증 테스트.
 */
@DisplayName("NaverNewsProperties")
class NaverNewsPropertiesTest {

    @Test
    @DisplayName("제외 언론사 코드는 숫자 3자리여야 한다")
    fun rejectMalformedPressCodes() {
        assertFailsWith<IllegalArgumentException> { properties(listOf("77")) }
        assertFailsWith<IllegalArgumentException> { properties(listOf("0077")) }
        assertFailsWith<IllegalArgumentException> { properties(listOf("07a")) }
    }

    @Test
    @DisplayName("빈 목록과 숫자 3자리 코드 목록을 받는다")
    fun acceptEmptyAndWellFormedPressCodes() {
        assertEquals(emptyList(), properties(emptyList()).excludedPressCodes)
        assertEquals(listOf("077", "091"), properties(listOf("077", "091")).excludedPressCodes)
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
