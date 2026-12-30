package me.rgunny.kachi.user.adapter.inbound.web.oauth

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import me.rgunny.kachi.user.adapter.inbound.web.exception.OAuth2LoginRejectedException
import org.slf4j.LoggerFactory
import org.springframework.security.core.AuthenticationException
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.web.authentication.AuthenticationFailureHandler
import org.springframework.web.util.UriComponentsBuilder

/**
 * 소셜 로그인에 실패한 사용자를 사유와 함께 프론트 콜백으로 이동시키는 핸들러.
 */
class OAuth2AuthenticationFailureHandler(
    private val redirectUri: String
) : AuthenticationFailureHandler {

    override fun onAuthenticationFailure(
        request: HttpServletRequest,
        response: HttpServletResponse,
        exception: AuthenticationException
    ) {
        response.sendRedirect(
            UriComponentsBuilder.fromUriString(redirectUri)
                .queryParam("error", reasonOf(exception).code)
                .build()
                .toUriString()
        )
    }

    private fun reasonOf(exception: AuthenticationException): OAuth2LoginFailureReason {
        if (exception is OAuth2LoginRejectedException) {
            return exception.reason
        }

        val errorCode = (exception as? OAuth2AuthenticationException)?.error?.errorCode
        if (errorCode == OAuth2ErrorCodes.ACCESS_DENIED) {
            return OAuth2LoginFailureReason.CANCELLED
        }

        // 콜백 주소에서 온 값은 형식에 맞을 때만 기록 (로그 줄 위조 방지)
        log.warn(
            "소셜 로그인 실패: type={}, errorCode={}",
            exception.javaClass.simpleName,
            errorCode?.takeIf(ERROR_CODE_FORMAT::matches)
        )
        return OAuth2LoginFailureReason.FAILED
    }

    private companion object {
        val log = LoggerFactory.getLogger(OAuth2AuthenticationFailureHandler::class.java)
        val ERROR_CODE_FORMAT = Regex("[a-z_]{1,64}")
    }
}
