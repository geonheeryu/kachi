package me.rgunny.kachi.e2e.support

import java.net.URI
import java.net.URLEncoder
import java.util.Base64

/**
 * gateway에 접속해 쿠키를 보관하는 사용자의 브라우저.
 */
class WebBrowser(private val gatewayUrl: String, private val json: JsonHttp) {
    private val http = BrowserHttp()

    /** gateway가 Redis에 저장한 이 브라우저의 세션 식별자(쿠키에는 base64로 실림). */
    val sessionId: String
        get() = Base64.getDecoder().decode(http.cookie(URI.create(gatewayUrl), "__Host-Http-session")).decodeToString()

    /** [account]로 Google 로그인을 마치고 세션 쿠키를 받는 함수. */
    fun loginWithGoogle(account: TestGoogleAccount) {
        // 1. 로그인을 시작해 Google의 인가 주소로 간다.
        val google = http.redirect(URI.create("$gatewayUrl/oauth2/authorization/google"))
        // 2. 계정을 골라 동의하고 gateway로 돌아온다.
        val loginHint = URLEncoder.encode(account.id, Charsets.UTF_8)
        val providerCallback = http.redirect(URI.create("$google&login_hint=$loginHint"))
        // 3. 로그인 코드를 받아 세션 쿠키로 바꾼다.
        val loginCallback = http.redirect(onGateway(providerCallback))
        val home = http.redirect(onGateway(loginCallback))
        check(home == URI.create("$gatewayUrl/")) { "로그인하지 못했다: $home" }
    }

    fun get(path: String): JsonHttpResponse = send("GET", path)

    /** 화면처럼 CSRF token을 받아 쓰기 요청에 넣는 함수. */
    fun write(method: String, path: String, body: Any? = null): JsonHttpResponse {
        val csrf = get("/csrf").expect(200).data
        return send(method, path, mapOf(csrf.path("headerName").asString() to csrf.path("token").asString()), body)
    }

    private fun send(method: String, path: String, headers: Map<String, String> = emptyMap(), body: Any? = null): JsonHttpResponse {
        val response = http.send(
            method,
            URI.create("$gatewayUrl$path"),
            headers + ("Content-Type" to "application/json"),
            body?.let(json.jsonMapper::writeValueAsString)
        )
        return json.read(response)
    }

    /** gateway의 공개 주소를 테스트 JVM이 접속하는 주소로 바꾸는 함수. */
    private fun onGateway(uri: URI): URI = URI.create("$gatewayUrl${uri.rawPath}?${uri.rawQuery}")
}
