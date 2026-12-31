package me.rgunny.kachi.user.adapter.outbound.auth

import me.rgunny.kachi.user.application.port.outbound.auth.RefreshTokenStorePort
import me.rgunny.kachi.user.application.token.StoredRefreshToken
import me.rgunny.kachi.user.domain.UserId
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.RedisScript
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * refresh token의 생존 여부를 Redis에 저장하고 재발급 때 새 token으로 회전하는 출력 어댑터.
 */
@Component
class RefreshTokenRedisAdapter(
    private val redisTemplate: StringRedisTemplate,
    private val rotateRefreshTokenScript: RedisScript<Long>,
    private val clock: Clock
) : RefreshTokenStorePort {

    override fun save(token: StoredRefreshToken) {
        val ttl = ttlUntil(token.expiresAt)
        if (ttl.isNegative || ttl.isZero) {
            return
        }

        redisTemplate.opsForValue().set(
            key(token.userId, token.id),
            VALUE,
            ttl
        )
    }

    override fun exists(userId: UserId, tokenId: String): Boolean {
        return redisTemplate.hasKey(key(userId, tokenId)) ?: false
    }

    /**
     * 기존 jti를 지우고 새 jti를 저장하는 함수(회전하지 못했으면 false).
     *
     * 삭제와 저장 사이에 다른 요청이 끼어들지 못하게 Lua script 하나로 실행한다.
     */
    override fun rotate(userId: UserId, oldTokenId: String, newToken: StoredRefreshToken): Boolean {
        val ttl = ttlUntil(newToken.expiresAt)
        if (ttl.isNegative || ttl.isZero) {
            return false
        }

        val result = redisTemplate.execute(
            rotateRefreshTokenScript,
            listOf(key(userId, oldTokenId), key(userId, newToken.id)),
            VALUE,
            ttl.toMillis().toString()
        )

        return result == 1L
    }

    override fun revoke(userId: UserId, tokenId: String) {
        redisTemplate.delete(key(userId, tokenId))
    }

    private fun ttlUntil(expiresAt: Instant): Duration {
        return Duration.between(Instant.now(clock), expiresAt)
    }

    private fun key(userId: UserId, tokenId: String): String {
        return "$KEY_PREFIX:${userId.value}:$tokenId"
    }

    companion object {
        private const val KEY_PREFIX = "refresh_token"
        private const val VALUE = "1"
    }
}
