package me.rgunny.kachi.gateway.support

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import me.rgunny.kachi.gateway.fixture.LoginTokensFixture

/**
 * 받은 요청을 기록하고 정한 응답을 돌려주는 user-service의 대역.
 */
class FakeUserService {

    val received = CopyOnWriteArrayList<ReceivedRequest>()

    /** internal 인증 API가 받은 요청. */
    val authReceived = CopyOnWriteArrayList<ReceivedRequest>()

    /** 응답을 보내기 전에 기다릴 latch(기본값은 바로 응답). */
    var responseGate: CountDownLatch = CountDownLatch(0)

    /** internal 인증 API가 응답을 보내기 전에 기다릴 latch(기본값은 바로 응답). */
    var authResponseGate: CountDownLatch = CountDownLatch(0)
    var status: Int = 200

    /** 소셜 로그인 경로가 답할 상태. */
    var socialLoginStatus: Int = 302
    var responseHeaders: Map<String, String> = emptyMap()
    var authStatus: Int = 200
    var authBody: String = TOKENS

    private val receivedSignal = Semaphore(0)
    private val authReceivedSignal = Semaphore(0)

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newVirtualThreadPerTaskExecutor()
        createContext("/") { exchange ->
            received += read(exchange)
            receivedSignal.release()
            responseGate.await()
            responseHeaders.forEach(exchange.responseHeaders::add)
            val social = "oauth2" in exchange.requestURI.path
            respond(exchange, if (social) socialLoginStatus else status, BODY)
        }
        createContext("/api/v1/internal/auth/") { exchange ->
            authReceived += read(exchange)
            authReceivedSignal.release()
            authResponseGate.await()
            exchange.responseHeaders.add("Content-Type", "application/json")
            respond(exchange, authStatus, authBody)
        }
        start()
    }

    val url: String = "http://127.0.0.1:${server.address.port}"

    fun reset() {
        clearReceived()
        clearAuthReceived()
        responseGate = CountDownLatch(0)
        authResponseGate = CountDownLatch(0)
        status = 200
        socialLoginStatus = 302
        responseHeaders = emptyMap()
        authStatus = 200
        authBody = TOKENS
    }

    /** 지금까지 받은 요청을 지워 [awaitReceived]가 다음 요청만 기다리게 하는 함수. */
    fun clearReceived() {
        received.clear()
        receivedSignal.drainPermits()
    }

    /** 지금까지 받은 인증 요청을 지워 [awaitAuthReceived]가 다음 요청만 기다리게 하는 함수. */
    fun clearAuthReceived() {
        authReceived.clear()
        authReceivedSignal.drainPermits()
    }

    /** 요청이 하나 올 때까지 기다리고 왔는지 답하는 함수. */
    fun awaitReceived(): Boolean = receivedSignal.tryAcquire(10, TimeUnit.SECONDS)

    /** 인증 요청이 하나 올 때까지 기다리고 왔는지 답하는 함수. */
    fun awaitAuthReceived(): Boolean = authReceivedSignal.tryAcquire(10, TimeUnit.SECONDS)

    fun failAuth(status: Int, code: String) {
        authStatus = status
        authBody = """{"success":false,"data":null,"error":{"code":"$code","message":"m"}}"""
    }

    /** 다음 재발급에서 돌려줄 토큰을 정하는 함수. */
    fun issueNext(accessToken: String, expiresAt: Instant, refreshToken: String) {
        authStatus = 200
        authBody = tokensBody(accessToken, expiresAt, refreshToken)
    }

    private fun read(exchange: HttpExchange): ReceivedRequest {
        return ReceivedRequest(
            method = exchange.requestMethod,
            uri = exchange.requestURI.toString(),
            headers = exchange.requestHeaders.mapKeys { it.key.lowercase() },
            body = exchange.requestBody.readAllBytes().decodeToString()
        )
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        exchange.sendResponseHeaders(status, 0)
        exchange.responseBody.use { it.write(body.toByteArray()) }
    }

    companion object {

        const val BODY = """{"success":true}"""

        private val TOKENS = tokensBody("access-1", LoginTokensFixture.EXPIRES_AT, "refresh-1")

        private fun tokensBody(accessToken: String, expiresAt: Instant, refreshToken: String): String {
            return """{"success":true,"data":{"accessToken":"$accessToken","accessTokenExpiresAt":"$expiresAt",""" +
                """"refreshToken":"$refreshToken","refreshTokenExpiresAt":"$expiresAt"},"error":null}"""
        }
    }
}
