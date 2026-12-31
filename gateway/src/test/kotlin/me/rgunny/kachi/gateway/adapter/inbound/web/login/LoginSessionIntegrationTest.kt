package me.rgunny.kachi.gateway.adapter.inbound.web.login

import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.redis.core.StringRedisTemplate

class LoginSessionIntegrationTest : GatewayIntegrationTest() {

    @Autowired
    private lateinit var redisTemplate: StringRedisTemplate

    @Test
    fun `provider에서 돌아오면 난수는 쿠키로, 해시는 user-service로 보낸다`() {
        val response = send(
            "GET",
            "/login/oauth2/code/google?code=c&state=s",
            mapOf("X-Login-Browser-Key-Hash" to "forged")
        )

        val keyCookie = setCookie(response, BROWSER_KEY_COOKIE)
        assertAttributes(keyCookie, "Path=/", "Secure", "HttpOnly", "SameSite=Lax", "Max-Age=60")
        val key = keyCookie.substringAfter("=").substringBefore(";")
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        assertEquals(
            listOf(Base64.getUrlEncoder().withoutPadding().encodeToString(hash)),
            userService.received.single().headers["x-login-browser-key-hash"]
        )
    }

    @Test
    fun `로그인 코드를 교환하면 토큰 없이 세션 쿠키만 준다`() {
        val response = send("GET", "/login/callback?code=login-code", mapOf("Cookie" to "$BROWSER_KEY_COOKIE=key"))

        val exchange = userService.authReceived.single()
        assertEquals("/api/v1/internal/auth/login-codes/exchange", exchange.uri)
        assertEquals(listOf("gateway-token"), exchange.headers["x-internal-token"])
        assertEquals("""{"code":"login-code","browserKey":"key"}""", exchange.body)

        assertEquals("/", response.headers().firstValue("Location").get())
        val sessionCookie = setCookie(response, SESSION_COOKIE)
        assertAttributes(sessionCookie, "Path=/", "Secure", "HttpOnly", "SameSite=Strict", "Max-Age=34560000")
        assertFalse("Domain" in sessionCookie)
        assertAttributes(setCookie(response, BROWSER_KEY_COOKIE), "Max-Age=0")
        assertFalse(Regex("access-1|refresh-1").containsMatchIn("${response.headers().map()}${response.body()}"))
    }

    @ParameterizedTest
    @CsvSource(
        "error=cancelled, cancelled",
        "error=email_in_use, email_in_use",
        "error=%0D%0AX:1, login_failed",
        "error=, login_failed",
        "code=login-code, login_failed",
        "x=1, login_failed"
    )
    fun `로그인에 실패하면 사유와 함께 로그인 화면으로 보낸다`(query: String, reason: String) {
        val response = send("GET", "/login/callback?$query")

        assertEquals("/login?error=$reason", response.headers().firstValue("Location").get())
        assertTrue(userService.authReceived.isEmpty())
    }

    @ParameterizedTest
    @CsvSource("401, INVALID_LOGIN_CODE", "403, INACTIVE_USER", "401, SERVICE_TOKEN_REQUIRED", "500, X")
    fun `코드를 교환하지 못하면 세션을 만들지 않는다`(status: Int, code: String) {
        userService.failAuth(status, code)

        val response = send("GET", "/login/callback?code=c", mapOf("Cookie" to "$BROWSER_KEY_COOKIE=key"))

        assertEquals("/login?error=login_failed", response.headers().firstValue("Location").get())
        assertFalse(response.headers().allValues("Set-Cookie").any { it.startsWith(SESSION_COOKIE) })
    }

    @Test
    fun `다시 로그인하기 시작하면 이전 세션을 끝낸다`() {
        val session = mapOf("Cookie" to login())
        userService.authReceived.clear()

        val response = send("GET", "/oauth2/authorization/google", session)

        assertEquals(302, response.statusCode())
        assertAttributes(setCookie(response, SESSION_COOKIE), "Max-Age=0")
        val revoke = userService.authReceived.single()
        assertEquals("/api/v1/internal/auth/logout", revoke.uri)
        assertEquals("""{"refreshToken":"refresh-1"}""", revoke.body)
        assertEquals(401, send("GET", "/api/v1/me", session).statusCode())
    }

    @Test
    fun `provider로 보내지 못하면 이전 세션을 남긴다`() {
        val session = mapOf("Cookie" to login())
        userService.socialLoginStatus = 500

        send("GET", "/oauth2/authorization/google", session)

        assertEquals(200, send("GET", "/api/v1/me", session).statusCode())
    }

    @Test
    fun `로그인하기 전의 세션 식별자를 이어 쓰지 않는다`() {
        val first = login()

        val response = send("GET", "/login/callback?code=c", mapOf("Cookie" to "$BROWSER_KEY_COOKIE=key; $first"))

        assertNotEquals(first, cookie(response, SESSION_COOKIE))
        assertEquals(401, send("GET", "/api/v1/me", mapOf("Cookie" to first)).statusCode())
    }

    @Test
    fun `세션이 없거나 모르는 세션이면 전달하지 않고 401로 답한다`() {
        for (path in listOf("/api/v1/me", "/csrf")) {
            for (headers in listOf(emptyMap(), mapOf("Cookie" to "$SESSION_COOKIE=unknown"))) {
                val response = send("GET", path, headers)

                assertEquals(401, response.statusCode())
                assertTrue("LOGIN_REQUIRED" in response.body())
                assertFalse(response.headers().map().containsKey("set-cookie"))
            }
        }
        assertTrue(userService.received.isEmpty())
    }

    @Test
    fun `세션은 14일 동안 보관하고 Java 직렬화로 저장하지 않는다`() {
        redisTemplate.connectionFactory!!.connection.use { it.serverCommands().flushDb() }
        login()

        val key = redisTemplate.keys("gateway:session:sessions:*").single()
        val ttl = Duration.ofSeconds(redisTemplate.getExpire(key))
        assertTrue(ttl > Duration.ofDays(13) && ttl <= Duration.ofDays(14), "ttl=$ttl")

        val values = redisTemplate.opsForHash<String, String>().entries(key)
        assertEquals(
            setOf("creationTime", "lastAccessedTime", "maxInactiveInterval", "sessionAttr:loginTokens", "sessionAttr:csrfToken"),
            values.keys
        )
        assertTrue(values.values.all { it.first() in "sli" })
    }

    @Test
    fun `값이 빠진 세션은 없는 세션으로 다루고 지운다`() {
        redisTemplate.connectionFactory!!.connection.use { it.serverCommands().flushDb() }
        val headers = mapOf("Cookie" to login())
        val key = redisTemplate.keys("gateway:session:sessions:*").single()
        redisTemplate.opsForHash<String, String>().delete(key, "creationTime")

        assertEquals(401, send("GET", "/api/v1/me", headers).statusCode())
        assertFalse(redisTemplate.hasKey(key))
    }

    @Test
    fun `쓰는 동안 세션의 14일을 다시 센다`() {
        redisTemplate.connectionFactory!!.connection.use { it.serverCommands().flushDb() }
        val headers = loggedInHeaders()
        val key = redisTemplate.keys("gateway:session:sessions:*").single()
        redisTemplate.expire(key, Duration.ofDays(1))

        send("GET", "/api/v1/me", headers)

        assertTrue(redisTemplate.getExpire(key) > Duration.ofDays(13).toSeconds())
    }

    private fun assertAttributes(cookie: String, vararg attributes: String) {
        val actual = cookie.split("; ")
        for (attribute in attributes) {
            assertTrue(attribute in actual, "$attribute: ${actual.drop(1)}")
        }
    }
}
