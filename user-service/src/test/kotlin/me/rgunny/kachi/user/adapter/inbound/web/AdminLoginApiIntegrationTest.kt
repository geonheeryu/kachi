package me.rgunny.kachi.user.adapter.inbound.web

import me.rgunny.kachi.user.UserServiceApplicationTestContainersConfig
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceTokenAuthenticationFilter
import me.rgunny.kachi.user.application.port.outbound.auth.AdminPersistencePort
import me.rgunny.kachi.user.config.AdminProperties
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.convention.TestBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(UserServiceApplicationTestContainersConfig::class)
@ExtendWith(OutputCaptureExtension::class)
@DisplayName("관리자 로그인 API 통합 테스트")
class AdminLoginApiIntegrationTest @Autowired constructor(
    private val mockMvc: MockMvc,
    private val adminPersistencePort: AdminPersistencePort,
    private val transactionTemplate: TransactionTemplate,
    private val adminProperties: AdminProperties
) {

    private val mapper = JsonMapper()

    @TestBean(methodName = "fixedClock")
    private lateinit var clock: Clock

    @AfterEach
    fun clearAttempts() {
        transactionTemplate.executeWithoutResult { adminPersistencePort.save(admin().succeed()) }
    }

    @Test
    @DisplayName("설정의 로그인 아이디와 비밀번호로 로그인하면 access token과 refresh token을 받는다")
    fun loginAdmin() {
        val response = login(adminProperties.loginId, adminProperties.password)

        assertEquals(200, response.status)
        assertEquals(
            setOf("accessToken", "accessTokenExpiresAt", "refreshToken", "refreshTokenExpiresAt"),
            json(response).get("data").propertyNames().toSet()
        )
    }

    @Test
    @DisplayName("다른 로그인 아이디, 형식이 틀린 로그인 아이디, 틀린 비밀번호, 72바이트를 넘는 비밀번호, 거부 중인 관리자의 응답이 모두 같다")
    fun answerFailuresAlike() {
        val loginId = adminProperties.loginId
        val unmatched = listOf(
            login("other-ops", adminProperties.password),
            login("admin@kachi.com", adminProperties.password),
            login(loginId, "wrong-admin-password"),
            login(loginId, "a".repeat(73))
        )
        repeat(Admin.MAX_ATTEMPTS) { login(loginId, "wrong-admin-password") }
        val responses = unmatched + login(loginId, adminProperties.password)

        assertEquals(setOf(401), responses.map { it.status }.toSet())
        assertEquals(1, responses.map { it.contentAsString }.toSet().size)
        assertEquals("ADMIN_LOGIN_FAILED", json(responses.first()).get("error").get("code").asString())
    }

    @ParameterizedTest
    @ValueSource(strings = ["{\"loginId\":\"kachi-ops\",\"password\":$SECRET}", "\"$SECRET\""])
    @DisplayName("JSON 형식이 틀린 요청은 400으로 거부하고 비밀번호를 로그와 응답에 남기지 않는다")
    fun hideMalformedBody(body: String, output: CapturedOutput) {
        val response = send(body)

        assertEquals(400, response.status)
        assertEquals("INVALID_REQUEST", json(response).get("error").get("code").asString())
        assertFalse(SECRET in output.all)
        assertFalse(SECRET in response.contentAsString)
    }

    private fun login(loginId: String, password: String): MockHttpServletResponse {
        return send(mapper.writeValueAsString(mapOf("loginId" to loginId, "password" to password)))
    }

    private fun send(body: String): MockHttpServletResponse {
        return mockMvc.post(ApiPaths.V1_INTERNAL_ADMIN_LOGIN) {
            header(ServiceTokenAuthenticationFilter.HEADER, GATEWAY_TOKEN)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andReturn().response
    }

    private fun admin(): Admin {
        return assertNotNull(transactionTemplate.execute { adminPersistencePort.findForUpdate() })
    }

    private fun json(response: MockHttpServletResponse): JsonNode = mapper.readTree(response.contentAsString)

    companion object {
        private const val SECRET = "plainpassword"
        private const val GATEWAY_TOKEN = "test-gateway-token"

        @JvmStatic
        fun fixedClock(): Clock = UserTestFixture.CLOCK
    }
}
