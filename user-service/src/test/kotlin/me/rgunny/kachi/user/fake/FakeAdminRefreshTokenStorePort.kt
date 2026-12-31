package me.rgunny.kachi.user.fake

import me.rgunny.kachi.user.application.port.outbound.auth.AdminRefreshTokenStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredAdminRefreshToken
import me.rgunny.kachi.user.domain.UserId

/**
 * 저장한 토큰을 순서대로 모으는 가짜 관리자 refresh token 저장소.
 */
class FakeAdminRefreshTokenStorePort : AdminRefreshTokenStorePort {

    val saved = mutableListOf<StoredAdminRefreshToken>()

    override fun save(token: StoredAdminRefreshToken) {
        saved += token
    }

    override fun findLoginVersion(adminId: UserId, tokenId: String): Int? = error("토큰을 찾지 않는다")

    override fun rotate(oldTokenId: String, newToken: StoredAdminRefreshToken): Boolean = error("토큰을 바꾸지 않는다")

    override fun revoke(adminId: UserId, tokenId: String) = error("토큰을 지우지 않는다")
}
