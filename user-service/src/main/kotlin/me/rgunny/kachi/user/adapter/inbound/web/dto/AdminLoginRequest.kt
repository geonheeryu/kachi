package me.rgunny.kachi.user.adapter.inbound.web.dto

import jakarta.validation.constraints.NotBlank

/**
 * 관리자 로그인 요청.
 */
class AdminLoginRequest(
    @field:NotBlank(message = "loginId는 필수입니다")
    val loginId: String,
    @field:NotBlank(message = "password는 필수입니다")
    val password: String
) {

    override fun toString(): String = "AdminLoginRequest(****)"
}
