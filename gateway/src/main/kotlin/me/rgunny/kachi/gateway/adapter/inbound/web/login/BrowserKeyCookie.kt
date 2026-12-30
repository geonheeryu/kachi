package me.rgunny.kachi.gateway.adapter.inbound.web.login

import java.time.Duration
import org.springframework.http.ResponseCookie

/**
 * 로그인 코드를 교환할 때까지 [BrowserKey]를 담아 두는 쿠키.
 */
object BrowserKeyCookie {

    const val NAME = "__Host-Http-login"

    fun of(browserKey: BrowserKey): ResponseCookie = build(browserKey.value, TTL)

    fun expired(): ResponseCookie = build("", Duration.ZERO)

    private fun build(value: String, maxAge: Duration): ResponseCookie {
        return ResponseCookie.from(NAME, value)
            .path("/")
            .secure(true)
            .httpOnly(true)
            // Strict 쿠키는 provider에서 시작한 이동에 실리지 않음
            .sameSite("Lax")
            .maxAge(maxAge)
            .build()
    }

    /** 로그인 코드의 수명(1분)과 같은 값. */
    private val TTL: Duration = Duration.ofMinutes(1)
}
