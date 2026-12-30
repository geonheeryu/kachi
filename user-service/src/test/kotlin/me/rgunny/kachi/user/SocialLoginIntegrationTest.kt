package me.rgunny.kachi.user

import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.fixture.UserTestFixture
import me.rgunny.kachi.user.support.StubGoogleOAuthServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.web.util.UriComponentsBuilder
import org.springframework.web.util.UriUtils
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(UserServiceApplicationTestContainersConfig::class)
@DisplayName("소셜 로그인 통합 테스트")
class SocialLoginIntegrationTest @Autowired constructor(
    private val mockMvc: MockMvc,
    private val userPersistencePort: UserPersistencePort
) {

    @Test
    @DisplayName("로그인을 마치면 토큰 대신 그 브라우저의 난수로만 교환할 수 있는 코드가 gateway로 간다")
    fun exchangeCodeAfterLogin() {
        val location = login(newAccount(), hashOf(BROWSER_KEY))

        val result = UriComponentsBuilder.fromUriString(location).build()
        assertEquals("http://localhost:8088/login/callback", location.substringBefore("?"))
        assertEquals(setOf("code"), result.queryParams.keys)
        assertNull(result.fragment)
        val response = exchange(result.queryParams.getFirst("code")!!, BROWSER_KEY)
        assertEquals(200, response.status)
        assertContains(response.contentAsString, "\"accessToken\":\"")
    }

    @Test
    @DisplayName("다른 브라우저의 난수로는 코드를 토큰으로 바꾸지 못한다")
    fun rejectOtherBrowser() {
        val location = login(newAccount(), hashOf(BROWSER_KEY))

        val response = exchange(location.substringAfter("?code="), "other-browser-key")

        assertEquals(401, response.status)
        assertContains(response.contentAsString, "INVALID_LOGIN_CODE")
    }

    @Test
    @DisplayName("브라우저 난수의 해시 없이 돌아온 로그인은 실패 사유와 함께 gateway로 간다")
    fun failWithoutBrowserKeyHash() {
        assertEquals(FAILED_URL, login(newAccount(), browserKeyHash = null))
    }

    @Test
    @DisplayName("탈퇴한 사용자의 로그인은 실패 사유와 함께 gateway로 간다")
    fun failForWithdrawnUser() {
        val account = newAccount()
        login(account, hashOf(BROWSER_KEY))
        val user = assertNotNull(
            userPersistencePort.findByAuthProviderAndProviderUserId(AuthProvider.GOOGLE, ProviderUserId.of(account))
        )
        userPersistencePort.save(user.deactivate(UserTestFixture.NOW))

        assertEquals(FAILED_URL, login(account, hashOf(BROWSER_KEY)))
    }

    /** [account]로 로그인을 마친 브라우저가 이동할 주소를 돌려주는 함수. */
    private fun login(account: String, browserKeyHash: String?): String {
        google.providerUserId = account
        val authorization = mockMvc.get("/oauth2/authorization/google").andReturn().response
        val parameters = UriComponentsBuilder.fromUriString(authorization.redirectedUrl!!).build(true).queryParams
        assertEquals("http://localhost:8088/login/oauth2/code/google", decode(parameters.getFirst("redirect_uri")!!))

        val callback = mockMvc.get("/login/oauth2/code/google") {
            cookie(*authorization.cookies)
            param("code", "google-code")
            param("state", decode(parameters.getFirst("state")!!))
            browserKeyHash?.let { header("X-Login-Browser-Key-Hash", it) }
        }.andReturn().response

        return assertNotNull(callback.redirectedUrl)
    }

    private fun exchange(code: String, browserKey: String): MockHttpServletResponse {
        return mockMvc.post("/api/v1/internal/auth/login-codes/exchange") {
            header("X-Internal-Token", "test-gateway-token")
            contentType = MediaType.APPLICATION_JSON
            content = """{"code":"$code","browserKey":"$browserKey"}"""
        }.andReturn().response
    }

    private fun newAccount(): String = UUID.randomUUID().toString()

    private fun hashOf(browserKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(browserKey.toByteArray())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun decode(value: String): String = UriUtils.decode(value, Charsets.UTF_8)

    companion object {
        private const val BROWSER_KEY = "browser-key"
        private const val FAILED_URL = "http://localhost:8088/login/callback?error=login_failed"
        private val google = StubGoogleOAuthServer()

        @JvmStatic
        @DynamicPropertySource
        fun googleProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.security.oauth2.client.provider.google.token-uri") { google.tokenUrl }
            registry.add("spring.security.oauth2.client.provider.google.user-info-uri") { google.userInfoUrl }
        }

        @JvmStatic
        @AfterAll
        fun closeStub() {
            google.close()
        }
    }
}
