package me.rgunny.kachi.gateway.adapter.inbound.web

import org.springframework.http.HttpHeaders
import org.springframework.web.servlet.function.ServerRequest

/**
 * 서비스로 넘기는 요청 header의 목록.
 *
 * 목록에 없는 header는 버린다.
 * 브라우저가 `Authorization`이나 서비스 토큰의 header를 직접 넣어도 서비스에 닿지 않는다.
 */
object ForwardedHeaders {

    private val ALLOWED = setOf(
        HttpHeaders.ACCEPT,
        HttpHeaders.ACCEPT_LANGUAGE,
        HttpHeaders.CONTENT_LENGTH,
        HttpHeaders.CONTENT_TYPE,
        HttpHeaders.USER_AGENT
    ).map(String::lowercase)

    /** user-service가 소셜 로그인을 시작한 브라우저를 알아보는 쿠키의 이름. */
    private const val AUTHORIZATION_REQUEST_COOKIE = "oauth2_authorization_request"

    fun keepForApi(request: ServerRequest): ServerRequest {
        return ServerRequest.from(request)
            .headers { headers -> headers.headerNames().filter { it.lowercase() !in ALLOWED }.forEach(headers::remove) }
            .build()
    }

    fun keepForSocialLogin(request: ServerRequest): ServerRequest {
        val cookie = request.cookies().getFirst(AUTHORIZATION_REQUEST_COOKIE)
        val kept = keepForApi(request)
        if (cookie == null) {
            return kept
        }

        return ServerRequest.from(kept)
            .headers { headers -> headers.set(HttpHeaders.COOKIE, "${cookie.name}=${cookie.value}") }
            .build()
    }
}
