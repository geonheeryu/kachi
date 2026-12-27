package me.rgunny.kachi.user.application.port.inbound.admin.model

import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.Email

/**
 * 설정에 적힌 관리자의 이메일과 비밀번호.
 */
data class SyncAdminAccountCommand(
    val email: Email,
    val password: AdminPassword
)
