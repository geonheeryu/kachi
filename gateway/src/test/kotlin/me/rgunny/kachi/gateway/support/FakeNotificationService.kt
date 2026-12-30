package me.rgunny.kachi.gateway.support

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * 받은 요청을 기록하고 정한 응답을 돌려주는 notification-service의 대역.
 */
class FakeNotificationService {

    val received = CopyOnWriteArrayList<ReceivedRequest>()

    /** 응답을 보내기 전에 기다릴 latch(기본값은 바로 응답). */
    var responseGate: CountDownLatch = CountDownLatch(0)

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newVirtualThreadPerTaskExecutor()
        createContext("/") { exchange ->
            received += ReceivedRequest(
                method = exchange.requestMethod,
                uri = exchange.requestURI.toString(),
                headers = exchange.requestHeaders.mapKeys { it.key.lowercase() },
                body = exchange.requestBody.readAllBytes().decodeToString()
            )
            responseGate.await()
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(BODY.toByteArray()) }
        }
        start()
    }

    val url: String = "http://127.0.0.1:${server.address.port}"

    fun reset() {
        received.clear()
        responseGate = CountDownLatch(0)
    }

    companion object {
        const val BODY = """{"success":true,"data":{"notifications":[],"nextCursor":null}}"""
    }
}
