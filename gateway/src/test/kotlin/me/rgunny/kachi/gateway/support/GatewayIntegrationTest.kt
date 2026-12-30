package me.rgunny.kachi.gateway.support

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import me.rgunny.kachi.gateway.fixture.UserLoginFixture
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

/**
 * 서비스의 대역과 Redis 컨테이너로 gateway를 띄우는 시험의 바탕.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["kachi.gateway.service-token=gateway-token"]
)
@Import(RedisTestContainersConfig::class, MutableClockConfig::class)
abstract class GatewayIntegrationTest {

    @LocalServerPort
    private var port: Int = 0

    @Autowired
    protected lateinit var clock: MutableClock

    protected val userService: FakeUserService = Companion.userService
    protected val notificationService: FakeNotificationService = Companion.notificationService

    @BeforeEach
    fun reset() {
        userService.reset()
        notificationService.reset()
        clock.now = UserLoginFixture.NOW
    }

    /** 소셜 로그인을 마친 브라우저의 세션 쿠키를 얻는 함수. */
    protected fun login(): String {
        val back = send("GET", "/login/oauth2/code/google?code=c&state=s")
        val response = send("GET", "/login/callback?code=login-code", mapOf("Cookie" to cookie(back, BROWSER_KEY_COOKIE)))
        assertEquals("/", response.headers().firstValue("Location").get())
        userService.clearReceived()

        return cookie(response, SESSION_COOKIE)
    }

    /** 로그인한 브라우저의 화면이 쓰기 요청에 넣는 header를 얻는 함수. */
    protected fun loggedInHeaders(session: String = login()): Map<String, String> {
        val body = send("GET", "/csrf", mapOf("Cookie" to session)).body()
        val token = Regex(""""token":"([^"]+)"""").find(body)!!.groupValues[1]

        return mapOf("Cookie" to session, "X-CSRF-TOKEN" to token)
    }

    protected fun send(
        method: String,
        uri: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null
    ): HttpResponse<String> {
        val publisher = body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$uri")).method(method, publisher)
        headers.forEach(request::header)
        if (body != null) {
            request.header("Content-Type", "application/json")
        }

        return client.send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    /** 응답이 심은 쿠키의 `이름=값`을 읽는 함수. */
    protected fun cookie(response: HttpResponse<String>, name: String): String {
        return setCookie(response, name).substringBefore(";")
    }

    protected fun setCookie(response: HttpResponse<String>, name: String): String {
        return response.headers().allValues("Set-Cookie").single { it.startsWith("$name=") }
    }

    companion object {

        const val SESSION_COOKIE = "__Host-Http-session"
        const val BROWSER_KEY_COOKIE = "__Host-Http-login"

        private val client = HttpClient.newHttpClient()
        private val userService = FakeUserService()
        private val notificationService = FakeNotificationService()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("kachi.gateway.user-service-url", userService::url)
            registry.add("kachi.gateway.notification-service-url", notificationService::url)
        }
    }
}
