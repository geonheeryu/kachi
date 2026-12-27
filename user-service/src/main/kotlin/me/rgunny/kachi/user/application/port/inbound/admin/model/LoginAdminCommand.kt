package me.rgunny.kachi.user.application.port.inbound.admin.model

/**
 * 관리자 로그인 요청의 이메일과 비밀번호.
 */
class LoginAdminCommand(
    val email: String,
    val password: String
) {

    override fun toString(): String = "LoginAdminCommand(****)"
}
