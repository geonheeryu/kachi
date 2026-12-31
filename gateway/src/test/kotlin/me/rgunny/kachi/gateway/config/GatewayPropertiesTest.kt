package me.rgunny.kachi.gateway.config

import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class GatewayPropertiesTest {

    @Test
    fun `http와 https 주소를 받는다`() {
        assertEquals("localhost", GatewayProperties(URI.create("http://localhost:8080"), "t").userServiceUrl.host)
        assertEquals("user.internal", GatewayProperties(URI.create("https://user.internal"), "t").userServiceUrl.host)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "localhost:8080", "/users", "ftp://localhost", "http:8080", "http://localhost:8080/users"])
    fun `http나 https로 시작하지 않거나, host가 없거나, 경로가 있는 주소는 거부한다`(value: String) {
        val exception = assertFailsWith<IllegalArgumentException> { GatewayProperties(URI.create(value), "t") }

        assertEquals(GatewayProperties.INVALID_URL_MESSAGE, exception.message)
    }

    @Test
    fun `서비스 토큰이 비어 있으면 거부한다`() {
        val exception = assertFailsWith<IllegalArgumentException> { GatewayProperties(URI.create("http://localhost:8080"), " ") }

        assertEquals(GatewayProperties.BLANK_TOKEN_MESSAGE, exception.message)
    }
}
