package me.rgunny.kachi.e2e.support

import io.netty.handler.codec.http.QueryStringDecoder
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import java.util.UUID

/**
 * 소셜 로그인의 redirect를 따라가는 브라우저와, 그 요청을 user-service에 전달하는 gateway의 역할을 함께 하는 HTTP 클라이언트.
 */
class OAuthLoginBrowser(
    private val userServiceUrl: String,
    private val http: JsonHttp,
    private val gatewayToken: String
) {
    private val client = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(5))
        .build()

    /** [account]로 Google 로그인을 마치고 로그인 코드와 바꾼 access token을 돌려주는 함수. */
    fun loginWithGoogle(account: TestGoogleAccount): String {
        // 1. 로그인을 시작해 Google의 인가 주소와 로그인 쿠키를 받는다.
        val started = redirect(URI.create("$userServiceUrl/oauth2/authorization/google"))
        // 2. 계정을 골라 동의하고 gateway의 콜백 주소를 받는다.
        val loginHint = URLEncoder.encode(account.id, Charsets.UTF_8)
        val providerCallback = redirect(URI.create("${started.location}&login_hint=$loginHint")).location
        // 3. 콜백을 브라우저 난수의 해시와 함께 user-service에 전달해 로그인 코드를 받는다.
        val browserKey = UUID.randomUUID().toString()
        val finished = redirect(
            URI.create("$userServiceUrl${providerCallback.rawPath}?${providerCallback.rawQuery}"),
            "Cookie" to started.cookies,
            "X-Login-Browser-Key-Hash" to hashOf(browserKey)
        )

        return exchange(codeOf(finished.location), browserKey)
    }

    private fun exchange(code: String, browserKey: String): String {
        return http.post(
            "$userServiceUrl/api/v1/internal/auth/login-codes/exchange",
            mapOf("code" to code, "browserKey" to browserKey),
            serviceToken = gatewayToken
        ).expect(200).data.path("accessToken").asText()
    }

    private fun redirect(uri: URI, vararg headers: Pair<String, String>): LoginRedirect {
        val request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).GET()
        headers.forEach { (name, value) -> request.header(name, value) }
        val response = client.send(request.build(), HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 302) { "${uri.path}의 응답이 302가 아니다: ${response.statusCode()} ${response.body()}" }

        return LoginRedirect(
            location = uri.resolve(response.headers().firstValue("Location").orElseThrow()),
            cookies = response.headers().allValues("Set-Cookie").joinToString("; ") { it.substringBefore(";") }
        )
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
