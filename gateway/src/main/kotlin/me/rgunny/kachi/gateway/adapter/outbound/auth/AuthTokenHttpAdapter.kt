package me.rgunny.kachi.gateway.adapter.outbound.auth

import me.rgunny.kachi.gateway.adapter.outbound.auth.dto.AuthErrorResponse
import me.rgunny.kachi.gateway.adapter.outbound.auth.dto.AuthTokenResponse
import me.rgunny.kachi.gateway.application.exception.AuthServiceException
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
        return requestTokens(EXCHANGE_PATH, mapOf("code" to code, "browserKey" to browserKey))
    }

    override fun refresh(refreshToken: String): LoginTokens {
        return requestTokens(REFRESH_PATH, mapOf("refreshToken" to refreshToken))
    }

    override fun revoke(refreshToken: String) {
        call { post(REVOKE_PATH, mapOf("refreshToken" to refreshToken)).toBodilessEntity() }
    }

    private fun requestTokens(path: String, body: Map<String, String>): LoginTokens {
        val response = call { post(path, body).body<AuthTokenResponse>() }

        return response?.data?.toLoginTokens() ?: throw AuthServiceException()
    }

    private fun <T> call(request: () -> T): T {
        return try {
            request()
        } catch (exception: RestClientResponseException) {
            throw if (errorCodeOf(exception) in LOGIN_REJECTIONS) LoginRejectedException() else AuthServiceException(exception)
        } catch (exception: RestClientException) {
            throw AuthServiceException(exception)
        }
    }

    private fun post(path: String, body: Map<String, String>): RestClient.ResponseSpec {
        return restClient.post()
            .uri(path)
            .contentType(MediaType.APPLICATION_JSON)
            .body(body)
            .retrieve()
    }

    /** 실패 응답의 본문에서 에러 코드를 읽는 함수(해석할 수 없는 본문은 null). */
    private fun errorCodeOf(exception: RestClientResponseException): String? {
        return try {
            exception.getResponseBodyAs(AuthErrorResponse::class.java)?.error?.code
        } catch (_: RestClientException) {
            null
        }
    }

    private companion object {

        const val EXCHANGE_PATH = "/api/v1/internal/auth/login-codes/exchange"
        const val REFRESH_PATH = "/api/v1/internal/auth/token/refresh"
        const val REVOKE_PATH = "/api/v1/internal/auth/logout"
        val LOGIN_REJECTIONS = setOf("INVALID_LOGIN_CODE", "INVALID_TOKEN", "INACTIVE_USER", "USER_NOT_FOUND")
    }
}
