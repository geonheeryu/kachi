package me.rgunny.kachi.gateway.adapter.inbound.web.login

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import me.rgunny.kachi.gateway.adapter.inbound.web.GatewayError
import me.rgunny.kachi.gateway.adapter.inbound.web.security.GatewayErrorWriter
import org.springframework.core.annotation.Order
import org.springframework.dao.DataAccessException
import org.springframework.http.HttpStatus
import org.springframework.session.web.http.SessionRepositoryFilter
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * 세션을 읽거나 저장하지 못한 요청에 답하는 필터.
 *
 * 세션은 [SessionRepositoryFilter]가 응답을 보내기 직전에 저장하므로 그 바깥에서 잡아야 한다.
 */
@Component
@Order(SessionRepositoryFilter.DEFAULT_ORDER - 1)
class SessionFailureFilter(
    private val errorWriter: GatewayErrorWriter
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        try {
            filterChain.doFilter(request, response)
        } catch (exception: Exception) {
            val causes = generateSequence<Throwable>(exception) { it.cause }.toList()
            when {
                response.isCommitted -> throw exception
                causes.any { it is DataAccessException } -> {
                    logger.warn("세션 저장소에서 답을 받지 못함: cause=${causes.last().javaClass.simpleName}")
                    response.reset()
                    errorWriter.write(response, HttpStatus.SERVICE_UNAVAILABLE, GatewayError.SESSION_UNAVAILABLE)
                }
                causes.any { it is IllegalStateException && it.message == INVALIDATED_SESSION } -> {
                    response.reset()
                    errorWriter.write(response, HttpStatus.UNAUTHORIZED, GatewayError.LOGIN_REQUIRED)
                }
                else -> throw exception
            }
        }
    }

    private companion object {

        /** 요청을 처리하는 사이에 로그아웃한 세션을 저장할 때 Spring Session이 던지는 예외의 메시지. */
        const val INVALIDATED_SESSION = "Session was invalidated"
    }
}
