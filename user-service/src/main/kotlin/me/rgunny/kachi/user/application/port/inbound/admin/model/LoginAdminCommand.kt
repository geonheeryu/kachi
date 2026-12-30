package me.rgunny.kachi.user.application.port.inbound.admin.model

/**
 * 관리자 로그인 요청의 로그인 아이디와 비밀번호.
 */
class LoginAdminCommand(
    val loginId: String,
    val password: String
) {

    override fun toString(): String = "LoginAdminCommand(****)"
}
