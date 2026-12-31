package me.rgunny.kachi.user.application.port.outbound.auth

import me.rgunny.kachi.user.application.token.StoredAdminRefreshToken
import me.rgunny.kachi.user.domain.UserId

/**
 * 관리자의 refresh token 저장소의 출력 포트.
 */
interface AdminRefreshTokenStorePort {

    /** 만료될 때까지 토큰을 저장하는 함수(이미 만료됐으면 저장하지 않음). */
    fun save(token: StoredAdminRefreshToken)

    /** 저장된 토큰의 로그인 정보 버전을 조회하는 함수(토큰이 없으면 null). */
    fun findLoginVersion(adminId: UserId, tokenId: String): Int?

    /**
     * 옛 토큰을 지우고 새 토큰을 저장하는 함수(옛 토큰이 없거나 새 토큰이 이미 만료됐으면 false).
     *
     * 같은 옛 토큰으로 겹친 요청은 하나만 성공해야 한다.
     */
    fun rotate(oldTokenId: String, newToken: StoredAdminRefreshToken): Boolean

    /** 토큰을 지우는 함수. */
    fun revoke(adminId: UserId, tokenId: String)
}
