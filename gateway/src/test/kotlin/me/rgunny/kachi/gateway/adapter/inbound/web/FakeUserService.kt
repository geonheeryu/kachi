package me.rgunny.kachi.gateway.adapter.inbound.web

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * 받은 요청을 기록하고 정한 응답을 돌려주는 user-service의 대역.
 */
class FakeUserService {

    val received = CopyOnWriteArrayList<ReceivedRequest>()
    var delay: Duration = Duration.ZERO
    var status: Int = 200
    var responseHeaders: Map<String, String> = emptyMap()

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newVirtualThreadPerTaskExecutor()
        createContext("/") { exchange ->
            received += ReceivedRequest(
                method = exchange.requestMethod,
                uri = exchange.requestURI.toString(),
                headers = exchange.requestHeaders.mapKeys { it.key.lowercase() },
                body = exchange.requestBody.readAllBytes().decodeToString()
            )
            Thread.sleep(delay)
            responseHeaders.forEach(exchange.responseHeaders::add)
            exchange.sendResponseHeaders(status, 0)
            exchange.responseBody.use { it.write(BODY.toByteArray()) }
        }
        start()
    }

    val url: String = "http://127.0.0.1:${server.address.port}"

    fun reset() {
        received.clear()
        delay = Duration.ZERO
        status = 200
        responseHeaders = emptyMap()
    }

    companion object {

        const val BODY = """{"success":true}"""
    }
}
