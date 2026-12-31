package me.rgunny.kachi.user.adapter.inbound.web

import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import me.rgunny.kachi.user.UserServiceApplicationTestContainersConfig
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceTokenAuthenticationFilter
import me.rgunny.kachi.user.application.port.inbound.admin.SyncAdminAccountUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand
import me.rgunny.kachi.user.application.port.inbound.auth.IssueAuthTokensUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensCommand
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.config.AdminProperties
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.convention.TestBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(UserServiceApplicationTestContainersConfig::class)
@DisplayName("관리자 토큰 API 통합 테스트")
class AdminTokenApiIntegrationTest @Autowired constructor(
    private val mockMvc: MockMvc,
    private val syncAdminAccountUseCase: SyncAdminAccountUseCase,
    private val issueAuthTokensUseCase: IssueAuthTokensUseCase,
    private val userPersistencePort: UserPersistencePort,
    private val adminProperties: AdminProperties
) {

    private val mapper = JsonMapper()

    @TestBean(methodName = "fixedClock")
    private lateinit var clock: Clock

    @Test
    @DisplayName("로그인으로 받은 refresh token으로 재발급하고, 로그아웃하면 더 재발급하지 못한다")
    fun refreshAndLogout() {
        val first = login()

        val refreshed = send(ADMIN_REFRESH, first)

        assertEquals(200, refreshed.status)
        assertEquals(TOKEN_FIELDS, data(refreshed).propertyNames().toSet())
        val second = refreshTokenOf(refreshed)
        assertNotEquals(first, second)
        assertRejected(send(ADMIN_REFRESH, first))

        assertEquals(200, send(ADMIN_LOGOUT, second).status)
        assertEquals(200, send(ADMIN_LOGOUT, second).status)
        assertRejected(send(ADMIN_REFRESH, second))
    }

    @Test
    @DisplayName("비밀번호를 바꾸면 그 전의 refresh token에 401 INVALID_TOKEN으로 답한다")
    fun rejectTokenBeforePasswordChange() {
        val token = login()

        try {
            changePassword("changed-admin-password")
            assertRejected(send(ADMIN_REFRESH, token))
        } finally {
            changePassword(adminProperties.password)
        }
    }

    @Test
    @DisplayName("사용자의 refresh token을 관리자 경로로 보내도 사용자의 토큰이 남는다")
    fun keepUserToken() {
        val user = userPersistencePort.save(UserTestFixture.user())
        val token = issueAuthTokensUseCase.issue(IssueAuthTokensCommand(user.id)).refreshToken

        assertRejected(send(ADMIN_REFRESH, token))
        assertEquals(200, send(ADMIN_LOGOUT, token).status)

        assertEquals(200, send(USER_REFRESH, token).status)
    }

    @Test
    @DisplayName("관리자의 refresh token을 사용자 경로로 보내도 관리자의 토큰이 남는다")
    fun keepAdminToken() {
        val token = login()

        val refreshed = send(USER_REFRESH, token)
        assertEquals(404, refreshed.status)
        assertEquals("USER_NOT_FOUND", errorCodeOf(refreshed))
        assertEquals(200, send(USER_LOGOUT, token).status)

        assertEquals(200, send(ADMIN_REFRESH, token).status)
    }

    @ParameterizedTest
    @ValueSource(strings = [ADMIN_REFRESH, ADMIN_LOGOUT])
    @DisplayName("토큰이 비어 있으면 400으로 거부한다")
    fun rejectBlankToken(path: String) {
        val response = send(path, " ")

        assertEquals(400, response.status)
        assertEquals("INVALID_REQUEST", errorCodeOf(response))
    }

    private fun login(): String {
        val body = mapOf("loginId" to adminProperties.loginId, "password" to adminProperties.password)

        return refreshTokenOf(send(ApiPaths.V1_INTERNAL_ADMIN_LOGIN, body))
    }

    private fun changePassword(password: String) {
        syncAdminAccountUseCase.sync(SyncAdminAccountCommand(AdminLoginId.of(adminProperties.loginId), AdminPassword.of(password)))
    }

    private fun send(path: String, refreshToken: String): MockHttpServletResponse = send(path, mapOf("refreshToken" to refreshToken))

    private fun send(path: String, body: Map<String, String>): MockHttpServletResponse {
        return mockMvc.post(path) {
            header(ServiceTokenAuthenticationFilter.HEADER, "test-gateway-token")
            contentType = MediaType.APPLICATION_JSON
            content = mapper.writeValueAsString(body)
        }.andReturn().response
    }

    private fun assertRejected(response: MockHttpServletResponse) {
        assertEquals(401, response.status)
        assertEquals("INVALID_TOKEN", errorCodeOf(response))
    }

    private fun refreshTokenOf(response: MockHttpServletResponse): String = data(response).get("refreshToken").asString()

    private fun data(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString).get("data")

    private fun errorCodeOf(response: MockHttpServletResponse): String {
        return mapper.readTree(response.contentAsString).get("error").get("code").asString()
    }

    companion object {
        private const val ADMIN_REFRESH = ApiPaths.V1_INTERNAL_ADMIN_TOKEN_REFRESH
        private const val ADMIN_LOGOUT = ApiPaths.V1_INTERNAL_ADMIN_LOGOUT
        private const val USER_REFRESH = ApiPaths.V1_INTERNAL_TOKEN_REFRESH
        private const val USER_LOGOUT = ApiPaths.V1_INTERNAL_LOGOUT
        private val TOKEN_FIELDS = setOf("accessToken", "accessTokenExpiresAt", "refreshToken", "refreshTokenExpiresAt")

        @JvmStatic
        fun fixedClock(): Clock = UserTestFixture.CLOCK
    }
}
