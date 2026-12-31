package me.rgunny.kachi.user.adapter.outbound.auth

import java.time.Clock
import java.time.Duration
import java.time.Instant
import me.rgunny.kachi.user.application.port.outbound.auth.AdminRefreshTokenStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredAdminRefreshToken
import me.rgunny.kachi.user.domain.UserId
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.RedisScript
import org.springframework.stereotype.Component

/**
 * 관리자의 refresh token을 Redis에 저장하고 교체하는 출력 어댑터.
 */
@Component
class AdminRefreshTokenRedisAdapter(
    private val redisTemplate: StringRedisTemplate,
    private val rotateRefreshTokenScript: RedisScript<Long>,
    private val clock: Clock
) : AdminRefreshTokenStorePort {

    override fun save(token: StoredAdminRefreshToken) {
        val ttlMillis = ttlMillisOf(token)
        if (ttlMillis <= 0) {
            return
        }

        redisTemplate.opsForValue().set(key(token.adminId, token.id), valueOf(token), Duration.ofMillis(ttlMillis))
    }

    override fun findLoginVersion(adminId: UserId, tokenId: String): Int? {
        return redisTemplate.opsForValue().get(key(adminId, tokenId))?.toInt()
    }

    override fun rotate(oldTokenId: String, newToken: StoredAdminRefreshToken): Boolean {
        val ttlMillis = ttlMillisOf(newToken)
        if (ttlMillis <= 0) {
            return false
        }

        val result = redisTemplate.execute(
            rotateRefreshTokenScript,
            listOf(key(newToken.adminId, oldTokenId), key(newToken.adminId, newToken.id)),
            valueOf(newToken),
            ttlMillis.toString()
        )

        return result == 1L
    }

    override fun revoke(adminId: UserId, tokenId: String) {
        redisTemplate.delete(key(adminId, tokenId))
    }

    private fun ttlMillisOf(token: StoredAdminRefreshToken): Long {
        return Duration.between(Instant.now(clock), token.expiresAt).toMillis()
    }

    private fun valueOf(token: StoredAdminRefreshToken): String = token.loginVersion.toString()

    private fun key(adminId: UserId, tokenId: String): String = "$KEY_PREFIX:${adminId.value}:$tokenId"

    private companion object {
        const val KEY_PREFIX = "refresh_token:admin"
    }
}
