package me.rgunny.kachi.gateway.support

import com.sun.net.httpserver.HttpExchange

/** 받은 요청을 시험이 비교할 값으로 옮기는 함수. */
fun HttpExchange.readRequest(): ReceivedRequest {
    return ReceivedRequest(
        method = requestMethod,
        uri = requestURI.toString(),
        headers = requestHeaders.mapKeys { it.key.lowercase() },
        body = requestBody.readAllBytes().decodeToString()
    )
}

/** 상태와 본문을 보내고 응답을 끝내는 함수. */
fun HttpExchange.respond(status: Int, body: String) {
    sendResponseHeaders(status, 0)
    responseBody.use { it.write(body.toByteArray()) }
}
