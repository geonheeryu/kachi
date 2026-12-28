package me.rgunny.kachi.user.application.port.inbound.auth.model

import me.rgunny.kachi.user.application.token.BrowserKeyHash
import me.rgunny.kachi.user.domain.UserId

/** 로그인 코드 발급 요청. */
data class IssueLoginCodeCommand(
    val userId: UserId,
    val browserKeyHash: BrowserKeyHash
)
