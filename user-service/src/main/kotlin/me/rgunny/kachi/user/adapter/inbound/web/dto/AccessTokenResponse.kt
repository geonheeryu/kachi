package me.rgunny.kachi.user.adapter.inbound.web.dto

import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminResult
import java.time.Instant

/**
 * refresh token 없이 access token만 담는 응답.
 */
data class AccessTokenResponse(
    val accessToken: String,
    val accessTokenExpiresAt: Instant
) {

    companion object {

        fun from(result: LoginAdminResult): AccessTokenResponse {
            return AccessTokenResponse(
                accessToken = result.accessToken,
                accessTokenExpiresAt = result.accessTokenExpiresAt
            )
        }
    }
}
