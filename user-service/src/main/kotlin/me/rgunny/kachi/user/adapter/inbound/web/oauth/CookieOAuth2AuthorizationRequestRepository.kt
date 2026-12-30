package me.rgunny.kachi.user.adapter.inbound.web.oauth

import jakarta.servlet.http.Cookie
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.jackson.SecurityJacksonModules
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

/**
 * OAuth2 authorization request를 서명한 쿠키에 보관하는 저장소.
 */
class CookieOAuth2AuthorizationRequestRepository(
    base64Secret: String
) : AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    private val signingKey: SecretKeySpec

    init {
        val secret = try {
            Base64.getDecoder().decode(base64Secret)
        } catch (exception: IllegalArgumentException) {
            throw IllegalArgumentException("쿠키의 비밀 값은 base64 문자열이어야 합니다", exception)
        }

        require(secret.size >= MIN_SECRET_BYTES) { "쿠키의 비밀 값은 ${MIN_SECRET_BYTES}바이트 이상이어야 합니다" }

        signingKey = SecretKeySpec(secret, HMAC_ALGORITHM)
    }

    override fun loadAuthorizationRequest(request: HttpServletRequest): OAuth2AuthorizationRequest? {
        // callback 요청 쿠키에서 authorization request 값을 찾는다.
        return request.cookies
            ?.firstOrNull { it.name == AUTHORIZATION_REQUEST_COOKIE_NAME }
            ?.value
            // 쿠키 값이 서버 서명과 일치하는 경우에만 역직렬화한다.
            ?.takeIf(::isValidCookieValue)
            ?.substringBefore(COOKIE_VALUE_SEPARATOR)
            ?.let(::deserialize)
    }

    override fun saveAuthorizationRequest(
        authorizationRequest: OAuth2AuthorizationRequest?,
        request: HttpServletRequest,
        response: HttpServletResponse
    ) {
        // 1. 저장할 값이 없으면 기존 authorization request 쿠키를 만료한다.
        if (authorizationRequest == null) {
            expireCookie(response)
            return
        }

        // 2. provider 이동 전 authorization request를 직렬화하고 서명해서 쿠키에 저장한다.
        response.addCookie(
            authorizationRequestCookie(
                signedCookieValue(serialize(authorizationRequest)),
                AUTHORIZATION_REQUEST_COOKIE_MAX_AGE_SECONDS
            )
        )
    }

    override fun removeAuthorizationRequest(
        request: HttpServletRequest,
        response: HttpServletResponse
    ): OAuth2AuthorizationRequest? {
        // 1. callback 검증에 사용할 기존 authorization request를 먼저 읽는다.
        val authorizationRequest = loadAuthorizationRequest(request)

        // 2. 한 번 사용한 authorization request는 재사용되지 않도록 쿠키를 만료한다.
        expireCookie(response)

        return authorizationRequest
    }

    private fun expireCookie(response: HttpServletResponse) {
        response.addCookie(authorizationRequestCookie("", 0))
    }

    private fun authorizationRequestCookie(value: String, maxAgeSeconds: Int): Cookie {
        return Cookie(AUTHORIZATION_REQUEST_COOKIE_NAME, value).apply {
            path = COOKIE_PATH
            isHttpOnly = true
            secure = true
            maxAge = maxAgeSeconds
            // Strict 쿠키는 provider에서 시작한 이동에 실리지 않음
            setAttribute("SameSite", "Lax")
        }
    }

    private fun serialize(authorizationRequest: OAuth2AuthorizationRequest): String {
        return Base64.getUrlEncoder().encodeToString(jsonMapper.writeValueAsBytes(authorizationRequest))
    }

    private fun deserialize(value: String): OAuth2AuthorizationRequest? {
        return try {
            jsonMapper.readValue(Base64.getUrlDecoder().decode(value), OAuth2AuthorizationRequest::class.java)
        } catch (exception: JacksonException) {
            null
        } catch (exception: IllegalArgumentException) {
            null
        }
    }

    private fun signedCookieValue(payload: String): String {
        return "$payload$COOKIE_VALUE_SEPARATOR${signature(payload)}"
    }

    private fun isValidCookieValue(value: String): Boolean {
        val payload = value.substringBefore(COOKIE_VALUE_SEPARATOR, "")
        val actualSignature = value.substringAfter(COOKIE_VALUE_SEPARATOR, "")

        if (payload.isBlank() || actualSignature.isBlank()) {
            return false
        }

        return MessageDigest.isEqual(
            signature(payload).toByteArray(),
            actualSignature.toByteArray()
        )
    }

    private fun signature(payload: String): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(signingKey)
        return Base64.getUrlEncoder().encodeToString(mac.doFinal(payload.toByteArray()))
    }

    companion object {
        private val jsonMapper = JsonMapper.builder()
            .addModules(SecurityJacksonModules.getModules(CookieOAuth2AuthorizationRequestRepository::class.java.classLoader))
            .build()

        /** 브라우저가 이 host의 서버가 https나 localhost에서 준 쿠키만 받는 이름. */
        private const val AUTHORIZATION_REQUEST_COOKIE_NAME = "__Host-Http-oauth2-request"

        private const val AUTHORIZATION_REQUEST_COOKIE_MAX_AGE_SECONDS = 180
        private const val COOKIE_VALUE_SEPARATOR = "."
        private const val COOKIE_PATH = "/"
        private const val HMAC_ALGORITHM = "HmacSHA256"
        private const val MIN_SECRET_BYTES = 32
    }
}
