package me.rgunny.kachi.user.adapter.inbound.web.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import me.rgunny.kachi.user.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.user.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.user.adapter.inbound.web.response.ErrorResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * access token이 없거나 유효하지 않은 요청에 401과 공통 오류 본문으로 답하는 entry point.
 */
@Component
class UnauthenticatedEntryPoint(
    private val jsonMapper: JsonMapper
) : AuthenticationEntryPoint {

    override fun commence(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authException: AuthenticationException
    ) {
        val errorCode = ErrorCode.ACCESS_TOKEN_REQUIRED

        response.status = errorCode.status.value()
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, AUTHENTICATION_SCHEME)
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = Charsets.UTF_8.name()
        response.writer.write(jsonMapper.writeValueAsString(ApiResponse.failure(ErrorResponse.of(errorCode))))
    }

    private companion object {
        const val AUTHENTICATION_SCHEME = "Bearer"
    }
}
