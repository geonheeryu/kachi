package me.rgunny.kachi.user.application.port.outbound.auth.model

import java.time.Instant
import me.rgunny.kachi.user.domain.UserId

/**
 * 저장소에 등록하는 관리자의 refresh token.
 */
data class StoredAdminRefreshToken(
    val id: String,
    val adminId: UserId,
    /** 로그인할 때 비밀번호를 확인한 관리자의 로그인 정보 버전. */
    val loginVersion: Int,
    val expiresAt: Instant
)
