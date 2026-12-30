package me.rgunny.kachi.user.config

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@DisplayName("OAuth2Properties")
class OAuth2PropertiesTest {

    @ParameterizedTest
    @ValueSource(strings = ["https://kachi.example", "https://kachi.example:8443", "http://localhost:8088"])
    @DisplayName("브라우저가 Secure 쿠키를 저장하는 gateway 주소를 받는다")
    fun acceptGatewayUrl(url: String) {
        assertEquals(URI(url), OAuth2Properties(url, "secret").gatewayUrl)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "kachi.example",
            "https://kachi.example ",
            "http://kachi.example",
            "ftp://localhost",
            "https://kachi.example/",
            "https://kachi.example/web",
            "https://kachi.example?a=b",
            "https://kachi.example#a",
            "https://user@kachi.example"
        ]
    )
    @DisplayName("비었거나, Secure 쿠키를 쓸 수 없거나, 주소 뒤에 다른 것이 붙은 값은 거부한다")
    fun rejectGatewayUrl(url: String) {
        val exception = assertFailsWith<IllegalArgumentException> { OAuth2Properties(url, "secret") }

        assertEquals(OAuth2Properties.INVALID_GATEWAY_URL_MESSAGE, exception.message)
    }
}
