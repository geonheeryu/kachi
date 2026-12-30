package me.rgunny.kachi.user.adapter.inbound.web.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken
import org.springframework.web.filter.OncePerRequestFilter

/** 서비스 토큰을 호출자의 인증으로 바꾸는 필터. */
class ServiceTokenAuthenticationFilter(
    private val callers: ServiceTokenCallers
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        request.getHeader(HEADER)?.let(callers::find)?.let(::authenticate)

        filterChain.doFilter(request, response)
    }

    private fun authenticate(caller: ServiceCaller) {
        val context = SecurityContextHolder.createEmptyContext()
        context.authentication =
            PreAuthenticatedAuthenticationToken(caller, null, listOf(SimpleGrantedAuthority(caller.authority)))
        SecurityContextHolder.setContext(context)
    }

    companion object {
        const val HEADER = "X-Internal-Token"
    }
}
