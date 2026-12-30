package me.rgunny.kachi.user.adapter.inbound.web.oauth

import me.rgunny.kachi.user.application.token.LoginCode
import org.springframework.web.util.UriComponentsBuilder
import java.net.URI

/**
 * 소셜 로그인의 결과를 실어 브라우저를 돌려보낼 gateway의 주소.
 */
class LoginResultUrl(
    private val gatewayUrl: URI
) {

    fun succeeded(code: LoginCode): String = withParameter("code", code.value)

    fun failed(reason: OAuth2LoginFailureReason): String = withParameter("error", reason.code)

    private fun withParameter(name: String, value: String): String {
        return UriComponentsBuilder.fromUri(gatewayUrl)
            .path(CALLBACK_PATH)
            .queryParam(name, value)
            .build()
            .toUriString()
    }

    private companion object {
        const val CALLBACK_PATH = "/login/callback"
    }
}
