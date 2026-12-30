package me.rgunny.kachi.gateway.support

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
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
    var status: Int = 200
    var responseHeaders: Map<String, String> = emptyMap()
    var authStatus: Int = 200
    var authBody: String = TOKENS

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newVirtualThreadPerTaskExecutor()
        createContext("/") { exchange ->
            received += read(exchange)
            responseGate.await()
            responseHeaders.forEach(exchange.responseHeaders::add)
            respond(exchange, status, BODY)
        }
        createContext("/api/v1/internal/auth/") { exchange ->
            authReceived += read(exchange)
            exchange.responseHeaders.add("Content-Type", "application/json")
            respond(exchange, authStatus, authBody)
        }
        start()
    }

    val url: String = "http://127.0.0.1:${server.address.port}"

    fun reset() {
        received.clear()
        authReceived.clear()
        responseGate = CountDownLatch(0)
        status = 200
        responseHeaders = emptyMap()
        authStatus = 200
        authBody = TOKENS
    }

    fun failAuth(status: Int, code: String) {
        authStatus = status
        authBody = """{"success":false,"data":null,"error":{"code":"$code","message":"m"}}"""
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

        private val TOKENS = """{"success":true,"data":{"accessToken":"access-1",""" +
            """"accessTokenExpiresAt":"${LoginTokensFixture.EXPIRES_AT}","refreshToken":"refresh-1",""" +
            """"refreshTokenExpiresAt":"${LoginTokensFixture.EXPIRES_AT}"},"error":null}"""
    }
}
