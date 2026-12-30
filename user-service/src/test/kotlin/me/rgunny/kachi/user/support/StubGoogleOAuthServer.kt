package me.rgunny.kachi.user.support

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress

/** 어느 code에나 [providerUserId]의 계정으로 답하는 Google 토큰, 사용자 정보 API의 stub. */
class StubGoogleOAuthServer : AutoCloseable {

    @Volatile
    var providerUserId: String = ""

    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext(TOKEN_PATH) { it.respond("""{"access_token":"google-token","token_type":"Bearer","expires_in":3599}""") }
        createContext(USER_INFO_PATH) {
            it.respond("""{"sub":"$providerUserId","name":"사용자","email":"$providerUserId@kachi.test","email_verified":true}""")
        }
        start()
    }

    val tokenUrl: String get() = "$baseUrl$TOKEN_PATH"
    val userInfoUrl: String get() = "$baseUrl$USER_INFO_PATH"

    private val baseUrl: String get() = "http://localhost:${server.address.port}"

    override fun close() {
        server.stop(0)
    }

    private fun HttpExchange.respond(json: String) {
        val body = json.toByteArray()
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(200, body.size.toLong())
        responseBody.use { it.write(body) }
    }

    private companion object {
        const val TOKEN_PATH = "/token"
        const val USER_INFO_PATH = "/userinfo"
    }
}
