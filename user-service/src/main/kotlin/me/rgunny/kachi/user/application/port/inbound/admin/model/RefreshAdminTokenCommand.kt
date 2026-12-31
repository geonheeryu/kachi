package me.rgunny.kachi.user.application.port.inbound.admin.model

/**
 * 관리자의 토큰 재발급 요청.
 */
class RefreshAdminTokenCommand(val refreshToken: String) {

    override fun toString(): String = "RefreshAdminTokenCommand(****)"
}
