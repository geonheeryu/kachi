package me.rgunny.kachi.user

import me.rgunny.kachi.user.adapter.outbound.auth.JwtTokenProvider
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.domain.UserId
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * 서블릿 컨테이너의 오류 dispatch까지 거친 응답 상태의 통합 테스트.
 *
 * MockMvc는 오류 dispatch를 재현하지 않아 실제 서버를 띄운다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(UserServiceApplicationTestContainersConfig::class)
@DisplayName("오류 응답의 상태 통합 테스트")
class ErrorStatusIntegrationTest @Autowired constructor(
    private val jwtTokenProvider: JwtTokenProvider,
    @param:LocalServerPort private val port: Int
) {

    @Test
    @DisplayName("토큰 없이 로그인이 필요한 API를 호출하면 401과 오류 코드를 받는다")
    fun respondUnauthorizedWithoutToken() {
        val response = send(request("/api/v1/me").GET())

        assertEquals(401, response.statusCode())
        assertContains(response.body(), "\"code\":\"ACCESS_TOKEN_REQUIRED\"")
    }

    @Test
    @DisplayName("로그인한 사용자가 없는 경로를 호출하면 404를 받는다")
    fun respondNotFoundForUnknownPath() {
        val response = send(request("/api/v1/unknown").header("Authorization", "Bearer ${accessToken()}").GET())

        assertEquals(404, response.statusCode())
    }

    @Test
    @DisplayName("로그인한 사용자가 지원하지 않는 메서드로 호출하면 405를 받는다")
    fun respondMethodNotAllowed() {
        val response = send(request("/api/v1/me").header("Authorization", "Bearer ${accessToken()}").PUT(body("{}")))

        assertEquals(405, response.statusCode())
    }

    @Test
    @DisplayName("gateway가 JSON이 아닌 본문을 보내면 400을 받는다")
    fun respondBadRequestForMalformedJson() {
        val response = send(request("/api/v1/internal/auth/token/refresh").header("X-Internal-Token", "test-gateway-token").POST(body("{")))

        assertEquals(400, response.statusCode())
    }

    @Test
    @DisplayName("토큰 없이 오류 경로를 직접 호출하면 401을 받는다")
    fun respondUnauthorizedForDirectErrorRequest() {
        assertEquals(401, send(request("/error").GET()).statusCode())
    }

    private fun accessToken(): String = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.USER).value

    private fun request(path: String): HttpRequest.Builder {
        return HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
    }

    private fun body(content: String): HttpRequest.BodyPublisher = HttpRequest.BodyPublishers.ofString(content)

    private fun send(request: HttpRequest.Builder): HttpResponse<String> {
        return HttpClient.newHttpClient().use {
            it.send(request.build(), HttpResponse.BodyHandlers.ofString())
        }
    }
}
