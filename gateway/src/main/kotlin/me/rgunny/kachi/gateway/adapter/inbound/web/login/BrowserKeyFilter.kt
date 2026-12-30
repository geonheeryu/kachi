package me.rgunny.kachi.gateway.adapter.inbound.web.login

import org.springframework.http.HttpHeaders
import org.springframework.web.servlet.function.HandlerFilterFunction
import org.springframework.web.servlet.function.HandlerFunction
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse

/**
 * provider에서 돌아온 브라우저에는 난수를 쿠키로, user-service에는 그 해시를 header로 보내는 필터.
 */
class BrowserKeyFilter : HandlerFilterFunction<ServerResponse, ServerResponse> {

    override fun filter(request: ServerRequest, next: HandlerFunction<ServerResponse>): ServerResponse {
        val browserKey = BrowserKey.issue()
        val response = next.handle(
            ServerRequest.from(request)
                .headers { it.set(HASH_HEADER, browserKey.hash()) }
                .build()
        )
        // user-service에 닿지 못해 gateway가 만든 오류 응답은 header를 고칠 수 없음
        if (response.statusCode().is3xxRedirection) {
            response.headers().add(HttpHeaders.SET_COOKIE, BrowserKeyCookie.of(browserKey).toString())
        }

        return response
    }

    private companion object {
        const val HASH_HEADER = "X-Login-Browser-Key-Hash"
    }
}
