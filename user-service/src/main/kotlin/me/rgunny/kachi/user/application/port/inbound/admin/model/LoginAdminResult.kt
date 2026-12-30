package me.rgunny.kachi.user.application.port.inbound.admin.model

import java.time.Instant

/**
 * 관리자 로그인으로 발급한 access token.
 */
data class LoginAdminResult(
    val accessToken: String,
    val accessTokenExpiresAt: Instant
)
