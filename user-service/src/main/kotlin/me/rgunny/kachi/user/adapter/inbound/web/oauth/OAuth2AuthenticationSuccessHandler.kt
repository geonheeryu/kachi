package me.rgunny.kachi.user.adapter.inbound.web.oauth

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import me.rgunny.kachi.user.adapter.inbound.web.exception.OAuth2LoginRejectedException
import me.rgunny.kachi.user.application.exception.InactiveUserException
import me.rgunny.kachi.user.application.port.inbound.auth.IssueLoginCodeUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueLoginCodeCommand
import me.rgunny.kachi.user.application.token.BrowserKeyHash
import me.rgunny.kachi.user.application.token.LoginCode
import me.rgunny.kachi.user.domain.UserId
import org.springframework.security.authentication.InternalAuthenticationServiceException
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.AuthenticationSuccessHandler

/**
 * 소셜 로그인에 성공한 브라우저를 로그인 코드와 함께 gateway로 돌려보내는 핸들러.
 */
class OAuth2AuthenticationSuccessHandler(
    private val issueLoginCodeUseCase: IssueLoginCodeUseCase,
    private val loginResultUrl: LoginResultUrl
) : AuthenticationSuccessHandler {

    override fun onAuthenticationSuccess(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authentication: Authentication
    ) {
        val user = authentication.principal as OAuth2AuthenticatedUser

        response.sendRedirect(loginResultUrl.succeeded(issueCode(user.userId, request)))
    }

    /**
     * [userId]의 로그인 코드를 요청에 실린 난수의 해시에 묶어 발급하는 함수.
     *
     * Spring Security의 로그인 필터는 AuthenticationException만 실패 처리로 넘긴다.
     */
    private fun issueCode(userId: UserId, request: HttpServletRequest): LoginCode {
        return try {
            val browserKeyHash = BrowserKeyHash.of(request.getHeader(BROWSER_KEY_HASH_HEADER).orEmpty())

            issueLoginCodeUseCase.issue(IssueLoginCodeCommand(userId, browserKeyHash)).code
        } catch (exception: InactiveUserException) {
            throw OAuth2LoginRejectedException(OAuth2LoginFailureReason.FAILED, exception)
        } catch (exception: RuntimeException) {
            throw InternalAuthenticationServiceException("로그인 코드를 발급하지 못했습니다", exception)
        }
    }

    private companion object {
        /** gateway가 브라우저의 쿠키에 넣은 난수의 해시를 싣는 header. */
        const val BROWSER_KEY_HASH_HEADER = "X-Login-Browser-Key-Hash"
    }
}
