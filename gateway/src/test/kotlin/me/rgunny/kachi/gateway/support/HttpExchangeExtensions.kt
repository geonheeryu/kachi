package me.rgunny.kachi.gateway.support

import com.sun.net.httpserver.HttpExchange

fun HttpExchange.readRequest(): ReceivedRequest {
    return ReceivedRequest(
        method = requestMethod,
        uri = requestURI.toString(),
        headers = requestHeaders.mapKeys { it.key.lowercase() },
        body = requestBody.readAllBytes().decodeToString()
    )
}

fun HttpExchange.respond(status: Int, body: String) {
    sendResponseHeaders(status, 0)
    responseBody.use { it.write(body.toByteArray()) }
}
