package me.rgunny.kachi.user.fake

import me.rgunny.kachi.user.application.port.outbound.auth.AdminRefreshTokenStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredAdminRefreshToken
import me.rgunny.kachi.user.domain.UserId

/**
 * 메모리 관리자 refresh token 저장소.
 */
class FakeAdminRefreshTokenStorePort : AdminRefreshTokenStorePort {

    private val stored = mutableListOf<StoredAdminRefreshToken>()

    val tokens: List<StoredAdminRefreshToken> get() = stored.toList()

    override fun save(token: StoredAdminRefreshToken) {
        stored += token
    }

    override fun findLoginVersion(adminId: UserId, tokenId: String): Int? = find(adminId, tokenId)?.loginVersion

    override fun rotate(oldTokenId: String, newToken: StoredAdminRefreshToken): Boolean {
        val old = find(newToken.adminId, oldTokenId) ?: return false
        stored -= old

        return stored.add(newToken)
    }

    override fun revoke(adminId: UserId, tokenId: String) {
        stored.removeAll { it.adminId == adminId && it.id == tokenId }
    }

    private fun find(adminId: UserId, tokenId: String): StoredAdminRefreshToken? {
        return stored.find { it.adminId == adminId && it.id == tokenId }
    }
}
