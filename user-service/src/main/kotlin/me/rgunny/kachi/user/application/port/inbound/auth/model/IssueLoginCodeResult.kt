package me.rgunny.kachi.user.application.port.inbound.auth.model

import me.rgunny.kachi.user.application.token.LoginCode

/** 로그인 코드 발급 결과. */
data class IssueLoginCodeResult(
    val code: LoginCode
)
