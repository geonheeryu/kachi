package me.rgunny.kachi.user.application.port.inbound.admin.model

import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.AdminPassword

/**
 * 설정에 적힌 관리자의 로그인 아이디와 비밀번호.
 */
data class SyncAdminAccountCommand(
    val loginId: AdminLoginId,
    val password: AdminPassword
)
