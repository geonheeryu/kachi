package me.rgunny.kachi.e2e.support

import io.netty.handler.codec.http.QueryStringDecoder
import io.netty.handler.codec.http.QueryStringEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * user-service가 부르는 Google OAuth2의 인가, 토큰, 사용자 정보 endpoint를 흉내 내는 stub.
 */
class TestGoogleOAuthServer : AutoCloseable {
    private val server = TestStubServer()
    private val accounts = ConcurrentHashMap<String, TestGoogleAccount>()
    private val accountsByCode = ConcurrentHashMap<String, TestGoogleAccount>()
    private val accountsByAccessToken = ConcurrentHashMap<String, TestGoogleAccount>()

    val port: Int get() = server.port

    init {
        server.route(AUTHORIZE_PATH, ::authorize)
        server.route(TOKEN_PATH, ::exchangeCode)
        server.route(USER_INFO_PATH, ::userInfo)
    }

    fun addAccount(account: TestGoogleAccount) {
        accounts[account.id] = account
    }

    override fun close() {
        server.close()
    }

    private fun authorize(request: TestStubRequest): TestStubResponse {
        val redirectUri = request.queryParameters["redirect_uri"] ?: return error(400, "invalid_request")
        val loginHint = request.queryParameters["login_hint"] ?: return accountPage(request)
        val account = accounts[loginHint] ?: return error(400, "invalid_request")
        val code = UUID.randomUUID().toString()
        accountsByCode[code] = account

        val location = QueryStringEncoder(redirectUri).apply {
            addParam("code", code)
            addParam("state", request.queryParameters["state"].orEmpty())
        }
        return TestStubResponse(statusCode = 302, body = "", headers = mapOf("Location" to location.toString()))
    }

    /** 사용자가 로그인할 계정을 고르는 화면을 만드는 함수. */
    private fun accountPage(request: TestStubRequest): TestStubResponse {
        val links = accounts.values.joinToString("") { account ->
            val authorize = QueryStringEncoder(AUTHORIZE_PATH).apply {
                request.queryParameters.forEach { (name, value) -> addParam(name, value) }
                addParam("login_hint", account.id)
            }
            """<a href="${authorize.toString().replace("&", "&amp;")}">${account.email}</a><br>"""
        }
        return TestStubResponse(statusCode = 200, body = "<!doctype html>$links", contentType = "text/html; charset=utf-8")
    }

    private fun exchangeCode(request: TestStubRequest): TestStubResponse {
        val form = QueryStringDecoder(request.body, false).parameters().mapValues { (_, values) -> values.first() }
        // 한 번만 쓸 수 있는 code
        val account = form["code"]?.let(accountsByCode::remove) ?: return error(400, "invalid_grant")
        val accessToken = UUID.randomUUID().toString()
        accountsByAccessToken[accessToken] = account
        return TestStubResponse(
            statusCode = 200,
            body = """{"access_token":"$accessToken","token_type":"Bearer","expires_in":3599,"scope":"email profile"}"""
        )
    }

    private fun userInfo(request: TestStubRequest): TestStubResponse {
        val accessToken = request.headers["authorization"].orEmpty().removePrefix("Bearer ")
        val account = accountsByAccessToken[accessToken] ?: return error(401, "invalid_token")
        return TestStubResponse(
            statusCode = 200,
            body = """{"sub":"${account.id}","name":"${account.name}","email":"${account.email}","email_verified":true}"""
        )
    }

    private fun error(statusCode: Int, code: String): TestStubResponse {
        return TestStubResponse(statusCode = statusCode, body = """{"error":"$code"}""")
    }

    companion object {
        const val AUTHORIZE_PATH = "/o/oauth2/v2/auth"
        const val TOKEN_PATH = "/token"
        const val USER_INFO_PATH = "/v3/userinfo"
    }
}
