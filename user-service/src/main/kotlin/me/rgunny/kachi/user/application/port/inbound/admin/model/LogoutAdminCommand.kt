package me.rgunny.kachi.user.application.port.inbound.admin.model

/**
 * 관리자의 로그아웃 요청.
 */
class LogoutAdminCommand(val refreshToken: String) {

    override fun toString(): String = "LogoutAdminCommand(****)"
}
