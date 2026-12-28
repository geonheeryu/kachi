package me.rgunny.kachi.user.adapter.outbound.auth

import me.rgunny.kachi.user.application.port.outbound.auth.LoginCodeStorePort
import me.rgunny.kachi.user.application.token.StoredLoginCode
import me.rgunny.kachi.user.domain.UserId
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.UUID

/**
 * 로그인 코드를 Redis에 저장하는 출력 어댑터.
 *
 * key는 `login_code:{code}`, value는 `{userId}:{browserKeyHash}`다.
 */
@Component
class LoginCodeRedisAdapter(
    private val redisTemplate: StringRedisTemplate
) : LoginCodeStorePort {

    override fun save(code: String, loginCode: StoredLoginCode, ttl: Duration) {
        redisTemplate.opsForValue().set(
            key(code),
            "${loginCode.userId.value}$VALUE_SEPARATOR${loginCode.browserKeyHash}",
            ttl
        )
    }

    override fun consume(code: String): StoredLoginCode? {
        val value = redisTemplate.opsForValue().getAndDelete(key(code)) ?: return null

        return StoredLoginCode(
            userId = UserId.of(UUID.fromString(value.substringBefore(VALUE_SEPARATOR))),
            browserKeyHash = value.substringAfter(VALUE_SEPARATOR)
        )
    }

    private fun key(code: String): String = "$KEY_PREFIX:$code"

    private companion object {
        const val KEY_PREFIX = "login_code"
        const val VALUE_SEPARATOR = ":"
    }
}
