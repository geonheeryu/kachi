package me.rgunny.kachi.user.adapter.inbound.web.oauth

import me.rgunny.kachi.user.adapter.inbound.web.exception.OAuth2LoginRejectedException
import me.rgunny.kachi.user.adapter.inbound.web.fake.FakeIssueLoginCodeUseCase
import me.rgunny.kachi.user.application.exception.InactiveUserException
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserStatus
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.InternalAuthenticationServiceException
import org.springframework.security.authentication.TestingAuthenticationToken
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@DisplayName("OAuth2AuthenticationSuccessHandler")
class OAuth2AuthenticationSuccessHandlerTest {

    private val userId = UserId.newId()

    @Test
    @DisplayName("로그인에 성공하면 브라우저 난수의 해시에 묶은 코드를 gateway의 콜백 주소에 싣는다")
    fun redirectWithLoginCode() {
        val useCase = FakeIssueLoginCodeUseCase()

        val redirectedUrl = login(useCase, BROWSER_KEY_HASH)

        assertEquals(userId, useCase.command?.userId)
        assertEquals(BROWSER_KEY_HASH, useCase.command?.browserKeyHash?.value)
        assertEquals("http://localhost:8088/login/callback?code=${useCase.code.value}", redirectedUrl)
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["", "short"])
    @DisplayName("브라우저 난수의 해시가 없거나 형식이 틀리면 코드를 만들지 않고 로그인을 실패시킨다")
    fun rejectWithoutBrowserKeyHash(browserKeyHash: String?) {
        val useCase = FakeIssueLoginCodeUseCase()

        assertFailsWith<InternalAuthenticationServiceException> { login(useCase, browserKeyHash) }
        assertNull(useCase.command)
    }

    @Test
    @DisplayName("활성 상태가 아닌 사용자는 로그인을 거부한다")
    fun rejectInactiveUser() {
        val useCase = FakeIssueLoginCodeUseCase(InactiveUserException(userId, UserStatus.DELETED))

        val exception = assertFailsWith<OAuth2LoginRejectedException> { login(useCase, BROWSER_KEY_HASH) }

        assertEquals(OAuth2LoginFailureReason.FAILED, exception.reason)
    }

    @Test
    @DisplayName("코드를 저장하지 못하면 로그인을 실패시킨다")
    fun failWhenCodeIsNotStored() {
        val useCase = FakeIssueLoginCodeUseCase(IllegalStateException())

        assertFailsWith<InternalAuthenticationServiceException> { login(useCase, BROWSER_KEY_HASH) }
    }

    private fun login(useCase: FakeIssueLoginCodeUseCase, browserKeyHash: String?): String? {
        val handler = OAuth2AuthenticationSuccessHandler(useCase, LoginResultUrl(URI("http://localhost:8088")))
        val request = MockHttpServletRequest().apply {
            browserKeyHash?.let { addHeader("X-Login-Browser-Key-Hash", it) }
        }
        val response = MockHttpServletResponse()
        val user = OAuth2AuthenticatedUser(userId, mapOf("sub" to "google-123"))

        handler.onAuthenticationSuccess(request, response, TestingAuthenticationToken(user, "oauth2"))

        return response.redirectedUrl
    }

    private companion object {
        val BROWSER_KEY_HASH = "a".repeat(43)
    }
}
