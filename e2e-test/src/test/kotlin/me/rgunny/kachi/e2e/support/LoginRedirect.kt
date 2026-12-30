package me.rgunny.kachi.e2e.support

import java.net.URI

/** 로그인 도중의 redirect 응답에서 다음에 갈 주소와 받은 쿠키. */
data class LoginRedirect(val location: URI, val cookies: String)
