package me.rgunny.kachi.user.adapter.inbound.web.dto

import jakarta.validation.constraints.NotBlank

/**
 * 관리자의 refresh token을 담은 재발급과 로그아웃 요청.
 */
class AdminRefreshTokenRequest(
    @field:NotBlank(message = "refreshToken은 필수입니다")
    val refreshToken: String
) {

    override fun toString(): String = "AdminRefreshTokenRequest(****)"
}
