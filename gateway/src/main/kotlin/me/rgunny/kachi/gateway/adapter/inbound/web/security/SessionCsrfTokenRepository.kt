package me.rgunny.kachi.gateway.adapter.inbound.web.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.servlet.http.HttpSession
import java.util.UUID
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.security.web.csrf.CsrfTokenRepository
import org.springframework.security.web.csrf.DefaultCsrfToken

/**
 * CSRF token을 문자열로 세션에 두는 저장소.
 */
class SessionCsrfTokenRepository : CsrfTokenRepository {

    override fun generateToken(request: HttpServletRequest): CsrfToken = token(newValue())

    override fun saveToken(token: CsrfToken?, request: HttpServletRequest, response: HttpServletResponse) {
        // 로그인하지 않은 요청이 세션을 만들지 않음
        val session = request.getSession(false) ?: return
        if (token == null) {
            session.removeAttribute(ATTRIBUTE)
        } else {
            session.setAttribute(ATTRIBUTE, token.token)
        }
    }

    override fun loadToken(request: HttpServletRequest): CsrfToken? {
        return (request.getSession(false)?.getAttribute(ATTRIBUTE) as? String)?.let(::token)
    }

    private fun token(value: String): CsrfToken = DefaultCsrfToken(HEADER, PARAMETER, value)

    companion object {

        private const val ATTRIBUTE = "csrfToken"
        private const val HEADER = "X-CSRF-TOKEN"
        private const val PARAMETER = "_csrf"

        /** 새 세션의 CSRF token을 정하는 함수. */
        fun issue(session: HttpSession) {
            session.setAttribute(ATTRIBUTE, newValue())
        }

        private fun newValue(): String = UUID.randomUUID().toString()
    }
}
