package me.rgunny.kachi.e2e.support

import io.netty.handler.codec.http.QueryStringDecoder
import java.net.CookieManager
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * 소셜 로그인의 redirect를 따라가는 브라우저 역할의 HTTP 클라이언트.
 */
class OAuthLoginBrowser(private val userServiceUrl: String) {

    /**
     * [account]로 Google 로그인을 마치고 user-service가 돌려준 access token을 꺼내는 함수.
     *
     * 호출마다 쿠키가 없는 새 브라우저로 시작한다.
     */
    fun loginWithGoogle(account: TestGoogleAccount): String {
        val client = HttpClient.newBuilder()
            .cookieHandler(CookieManager())
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build()

        // 1. 로그인을 시작해 Google의 인가 주소를 받는다.
        val authorizationUri = client.redirectOf(URI.create("$userServiceUrl/oauth2/authorization/google"))
        // 2. 계정을 골라 동의하고 user-service의 콜백 주소를 받는다.
        val loginHint = URLEncoder.encode(account.id, Charsets.UTF_8)
        val callbackUri = client.redirectOf(URI.create("$authorizationUri&login_hint=$loginHint"))
        // 3. 콜백을 불러 토큰이 실린 화면 주소를 받는다.
        val frontendUri = client.redirectOf(callbackUri)

        val fragment = QueryStringDecoder(frontendUri.rawFragment.orEmpty(), false).parameters()
        return checkNotNull(fragment["accessToken"]?.single()) { "화면 주소에 access token이 없다" }
    }

    private fun HttpClient.redirectOf(uri: URI): URI {
        val request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).GET().build()
        val response = send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 302) { "${uri.path}의 응답이 302가 아니다: ${response.statusCode()} ${response.body()}" }
        return uri.resolve(response.headers().firstValue("Location").orElseThrow())
    }
}
