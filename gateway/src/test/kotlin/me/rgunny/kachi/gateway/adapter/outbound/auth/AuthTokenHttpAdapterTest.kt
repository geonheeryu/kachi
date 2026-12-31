package me.rgunny.kachi.gateway.adapter.outbound.auth

import java.net.SocketTimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import me.rgunny.kachi.gateway.application.exception.AuthServiceException
import me.rgunny.kachi.gateway.application.exception.LoginRejectedException
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient

class AuthTokenHttpAdapterTest {

    private val builder = RestClient.builder()
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val adapter = AuthTokenHttpAdapter(builder.build())

    @ParameterizedTest
    @CsvSource("401, INVALID_LOGIN_CODE", "403, INACTIVE_USER", "404, USER_NOT_FOUND")
    fun `로그인할 수 없는 사용자나 코드는 거절로 읽는다`(status: Int, code: String) {
        respond(EXCHANGE_PATH, status, """{"success":false,"data":null,"error":{"code":"$code","message":"m"}}""")

        assertFailsWith<LoginRejectedException> { adapter.exchange("code", "key") }
    }

    @ParameterizedTest
    @CsvSource("401, INVALID_TOKEN", "403, INACTIVE_USER", "404, USER_NOT_FOUND")
    fun `더 쓸 수 없는 refresh token도 거절로 읽는다`(status: Int, code: String) {
        respond(REFRESH_PATH, status, """{"success":false,"data":null,"error":{"code":"$code","message":"m"}}""")

        assertFailsWith<LoginRejectedException> { adapter.refresh("refresh-1") }
    }

    @ParameterizedTest
    @CsvSource("401, SERVICE_TOKEN_REQUIRED", "403, SERVICE_CALLER_NOT_ALLOWED", "500, INTERNAL_ERROR")
    fun `서비스 토큰의 오류와 user-service의 고장은 거절로 읽지 않는다`(status: Int, code: String) {
        respond(EXCHANGE_PATH, status, """{"success":false,"data":null,"error":{"code":"$code","message":"m"}}""")

        assertFailsWith<AuthServiceException> { adapter.exchange("code", "key") }
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = ["401 | <html>", "401 | ''", "200 | ''", "200 | <html>", "200 | {\"success\":true,\"data\":null}", "302 | ''"]
    )
    fun `해석할 수 없는 응답은 인증 API의 실패다`(status: Int, body: String) {
        respond(EXCHANGE_PATH, status, body)

        assertFailsWith<AuthServiceException> { adapter.exchange("code", "key") }
    }

    @Test
    fun `제한 시간 안에 답이 없으면 원인을 남긴다`() {
        server.expect(requestTo(EXCHANGE_PATH)).andRespond(withException(SocketTimeoutException()))

        val exception = assertFailsWith<AuthServiceException> { adapter.exchange("code", "key") }

        assertIs<ResourceAccessException>(exception.cause)
        assertEquals("AUTH_SERVICE_CALL_FAILED", exception.errorCode.code)
    }

    @ParameterizedTest
    @ValueSource(ints = [401, 500])
    fun `폐기의 실패도 인증 API의 실패로 바꾼다`(status: Int) {
        respond(REVOKE_PATH, status, "")

        assertFailsWith<AuthServiceException> { adapter.revoke("refresh-1") }
    }

    private fun respond(path: String, status: Int, body: String) {
        server.expect(requestTo(path))
            .andRespond(withStatus(HttpStatus.valueOf(status)).contentType(MediaType.APPLICATION_JSON).body(body))
    }

    private companion object {
        const val EXCHANGE_PATH = "/api/v1/internal/auth/login-codes/exchange"
        const val REFRESH_PATH = "/api/v1/internal/auth/token/refresh"
        const val REVOKE_PATH = "/api/v1/internal/auth/logout"
    }
}
