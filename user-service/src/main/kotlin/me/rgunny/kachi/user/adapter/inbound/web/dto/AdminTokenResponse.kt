package me.rgunny.kachi.user.adapter.inbound.web.dto

import java.time.Instant
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminResult
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenResult

/**
 * 관리자에게 발급한 access token과 refresh token의 응답.
 */
class AdminTokenResponse(
    val accessToken: String,
    val accessTokenExpiresAt: Instant,
    val refreshToken: String,
    val refreshTokenExpiresAt: Instant
) {

    override fun toString(): String = "AdminTokenResponse(****)"

    companion object {

        fun from(result: LoginAdminResult): AdminTokenResponse {
            return AdminTokenResponse(
                accessToken = result.accessToken,
                accessTokenExpiresAt = result.accessTokenExpiresAt,
                refreshToken = result.refreshToken,
                refreshTokenExpiresAt = result.refreshTokenExpiresAt
            )
        }

        fun from(result: RefreshAdminTokenResult): AdminTokenResponse {
            return AdminTokenResponse(
                accessToken = result.accessToken,
                accessTokenExpiresAt = result.accessTokenExpiresAt,
                refreshToken = result.refreshToken,
                refreshTokenExpiresAt = result.refreshTokenExpiresAt
            )
        }
    }
}
