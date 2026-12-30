package me.rgunny.kachi.gateway.adapter.outbound.auth

import me.rgunny.kachi.gateway.adapter.outbound.auth.dto.AuthErrorResponse
import me.rgunny.kachi.gateway.adapter.outbound.auth.dto.AuthTokenResponse
import me.rgunny.kachi.gateway.application.exception.LoginRejectedException
import me.rgunny.kachi.gateway.application.port.outbound.auth.AuthTokenPort
import me.rgunny.kachi.gateway.domain.LoginTokens
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import org.springframework.web.client.body

/**
 * user-service의 internal 인증 API를 부르는 어댑터.
 */
class AuthTokenHttpAdapter(
    private val restClient: RestClient
) : AuthTokenPort {

    override fun exchange(code: String, browserKey: String): LoginTokens {
        val response = try {
            post(EXCHANGE_PATH, mapOf("code" to code, "browserKey" to browserKey)).body<AuthTokenResponse>()
        } catch (exception: RestClientResponseException) {
            throw if (errorCodeOf(exception) in LOGIN_REJECTIONS) LoginRejectedException() else exception
        }

        return response?.data?.toLoginTokens() ?: throw RestClientException("인증 API의 응답에 본문이 없습니다")
    }

    override fun revoke(refreshToken: String) {
        post(REVOKE_PATH, mapOf("refreshToken" to refreshToken)).toBodilessEntity()
    }

    private fun post(path: String, body: Map<String, String>): RestClient.ResponseSpec {
        return restClient.post()
            .uri(path)
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
            .retrieve()
    }

    /** 상태 코드로는 사용자의 거절과 서비스 토큰의 설정 오류를 구분할 수 없다. 둘 다 401로 온다. */
    private fun errorCodeOf(exception: RestClientResponseException): String? {
        return try {
            exception.getResponseBodyAs(AuthErrorResponse::class.java)?.error?.code
        } catch (_: RestClientException) {
            null
        }
    }

    private companion object {

        const val EXCHANGE_PATH = "/api/v1/internal/auth/login-codes/exchange"
        const val REVOKE_PATH = "/api/v1/internal/auth/logout"
        val LOGIN_REJECTIONS = setOf("INVALID_LOGIN_CODE", "INACTIVE_USER", "USER_NOT_FOUND")
    }
}
