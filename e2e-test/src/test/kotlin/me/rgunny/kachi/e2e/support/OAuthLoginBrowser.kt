package me.rgunny.kachi.e2e.support

import io.netty.handler.codec.http.QueryStringDecoder
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

/**
 * 브라우저와 gateway의 역할을 함께 해 사용자의 access token을 얻는 HTTP 클라이언트.
 *
 * gateway는 토큰을 브라우저에 주지 않는다.
 */
class OAuthLoginBrowser(
    private val userServiceUrl: String,
    private val http: JsonHttp,
    private val gatewayToken: String
) {
    /** [account]로 Google 로그인을 마치고 로그인 코드와 바꾼 access token을 돌려주는 함수. */
    fun loginWithGoogle(account: TestGoogleAccount): String {
        val browser = BrowserHttp()
        // 1. 로그인을 시작해 Google의 인가 주소와 로그인 쿠키를 받는다.
        val google = browser.redirect(URI.create("$userServiceUrl/oauth2/authorization/google"))
        // 2. 계정을 골라 동의하고 gateway의 콜백 주소를 받는다.
        val loginHint = URLEncoder.encode(account.id, Charsets.UTF_8)
        val providerCallback = browser.redirect(URI.create("$google&login_hint=$loginHint"))
        // 3. 콜백을 브라우저 난수의 해시와 함께 user-service에 전달해 로그인 코드를 받는다.
        val browserKey = UUID.randomUUID().toString()
        val loginCallback = browser.redirect(
            URI.create("$userServiceUrl${providerCallback.rawPath}?${providerCallback.rawQuery}"),
            mapOf("X-Login-Browser-Key-Hash" to hashOf(browserKey))
        )

        return exchange(codeOf(loginCallback), browserKey)
    }

    private fun exchange(code: String, browserKey: String): String {
        return http.post(
            "$userServiceUrl/api/v1/internal/auth/login-codes/exchange",
            mapOf("code" to code, "browserKey" to browserKey),
            serviceToken = gatewayToken
        ).expect(200).data.path("accessToken").asText()
    }

    private fun codeOf(location: URI): String {
        val parameters = QueryStringDecoder(location).parameters()
        return checkNotNull(parameters["code"]?.single()) { "로그인 결과에 코드가 없다: ${parameters["error"]}" }
    }

    /** [browserKey]의 SHA-256을 padding 없는 base64url로 적는 함수. */
    private fun hashOf(browserKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(browserKey.toByteArray())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }
}
