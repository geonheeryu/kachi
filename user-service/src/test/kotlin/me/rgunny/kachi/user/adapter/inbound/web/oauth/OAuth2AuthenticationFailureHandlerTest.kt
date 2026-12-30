package me.rgunny.kachi.user.adapter.inbound.web.oauth

import me.rgunny.kachi.user.adapter.inbound.web.exception.OAuth2LoginRejectedException
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.InternalAuthenticationServiceException
import org.springframework.security.core.AuthenticationException
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import java.net.URI
import kotlin.test.assertEquals

@DisplayName("OAuth2AuthenticationFailureHandler")
class OAuth2AuthenticationFailureHandlerTest {

    private val handler = OAuth2AuthenticationFailureHandler(LoginResultUrl(URI("http://localhost:8088")))

    @Test
    @DisplayName("가입 규칙이 거부하면 그 사유를 gateway의 콜백 주소에 싣는다")
    fun redirectWithRejectedReason() {
        val exception = OAuth2LoginRejectedException(OAuth2LoginFailureReason.EMAIL_IN_USE, RuntimeException())

        assertEquals("http://localhost:8088/login/callback?error=email_in_use", redirectedUrl(exception))
    }

    @Test
    @DisplayName("provider의 화면에서 취소하면 취소 사유를 싣는다")
    fun redirectWhenCancelled() {
        val exception = OAuth2AuthenticationException("access_denied")

        assertEquals("http://localhost:8088/login/callback?error=cancelled", redirectedUrl(exception))
    }

    @Test
    @DisplayName("모르는 오류 코드는 주소에 싣지 않고 실패로만 알린다")
    fun hideUnknownErrorCode() {
        val exception = OAuth2AuthenticationException("<script>\nlogin")

        assertEquals("http://localhost:8088/login/callback?error=login_failed", redirectedUrl(exception))
    }

    @Test
    @DisplayName("사용자를 처리하지 못하면 실패로 알린다")
    fun redirectWhenInternalFailure() {
        val exception = InternalAuthenticationServiceException("소셜 로그인 사용자를 처리하지 못했습니다")

        assertEquals("http://localhost:8088/login/callback?error=login_failed", redirectedUrl(exception))
    }

    private fun redirectedUrl(exception: AuthenticationException): String? {
        val response = MockHttpServletResponse()

        handler.onAuthenticationFailure(MockHttpServletRequest(), response, exception)

        return response.redirectedUrl
    }
}
