package me.rgunny.kachi.user.application.port.inbound.admin.model

import java.time.Instant

/**
 * 관리자에게 재발급한 access token과 refresh token.
 */
class RefreshAdminTokenResult(
    val accessToken: String,
    val accessTokenExpiresAt: Instant,
    val refreshToken: String,
    val refreshTokenExpiresAt: Instant
) {

    override fun toString(): String = "RefreshAdminTokenResult(****)"
}
