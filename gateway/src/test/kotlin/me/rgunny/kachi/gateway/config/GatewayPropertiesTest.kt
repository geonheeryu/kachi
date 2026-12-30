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
        assertEquals("localhost", properties(userServiceUrl = "http://localhost:8080").userServiceUrl.host)
        assertEquals("notification.internal", properties(notificationServiceUrl = "https://notification.internal").notificationServiceUrl.host)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "localhost:8080", "/users", "ftp://localhost", "http:8080", "http://localhost:8080/users"])
    fun `http나 https로 시작하지 않거나, host가 없거나, 경로가 있는 주소는 거부한다`(value: String) {
        val userService = assertFailsWith<IllegalArgumentException> { properties(userServiceUrl = value) }
        val notificationService = assertFailsWith<IllegalArgumentException> { properties(notificationServiceUrl = value) }

        assertEquals(GatewayProperties.INVALID_USER_SERVICE_URL_MESSAGE, userService.message)
        assertEquals(GatewayProperties.INVALID_NOTIFICATION_SERVICE_URL_MESSAGE, notificationService.message)
    }

    @Test
    fun `서비스 토큰이 비어 있으면 거부한다`() {
        val exception = assertFailsWith<IllegalArgumentException> { properties(serviceToken = " ") }

        assertEquals(GatewayProperties.BLANK_TOKEN_MESSAGE, exception.message)
    }

    private fun properties(
        userServiceUrl: String = "http://localhost:8080",
        notificationServiceUrl: String = "http://localhost:8084",
        serviceToken: String = "t"
    ): GatewayProperties {
        return GatewayProperties(URI.create(userServiceUrl), URI.create(notificationServiceUrl), serviceToken)
    }
}
