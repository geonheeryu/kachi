package me.rgunny.kachi.user.application.port.outbound.auth

import me.rgunny.kachi.user.application.token.StoredRefreshToken
import me.rgunny.kachi.user.domain.UserId

/**
 * refresh token 저장, 검증, 회전 기능을 application 계층에 제공하는 출력 포트
 */
interface RefreshTokenStorePort {

    fun save(token: StoredRefreshToken)

    fun exists(userId: UserId, tokenId: String): Boolean

    /**
     * 기존 token을 지우고 새 token을 저장하는 함수(회전하지 못했으면 false).
     *
     * 같은 기존 token으로 겹친 요청은 하나만 성공해야 한다.
     */
    fun rotate(userId: UserId, oldTokenId: String, newToken: StoredRefreshToken): Boolean

    fun revoke(userId: UserId, tokenId: String)
}
