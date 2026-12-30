package me.rgunny.kachi.gateway.adapter.outbound.session

import java.time.Duration
import java.util.UUID
import me.rgunny.kachi.gateway.application.port.outbound.session.RefreshLockPort
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import org.springframework.stereotype.Component

/**
 * Redis의 key 하나로 세션마다 재발급을 하나로 묶는 어댑터.
 */
@Component
class RefreshLockRedisAdapter(
    private val redisTemplate: StringRedisTemplate
) : RefreshLockPort {

    override fun tryAcquire(sessionId: String): String? {
        val owner = UUID.randomUUID().toString()
        val acquired = redisTemplate.opsForValue().setIfAbsent(key(sessionId), owner, LOCK_TTL)

        return owner.takeIf { acquired == true }
    }

    override fun release(sessionId: String, owner: String) {
        redisTemplate.execute(RELEASE_SCRIPT, listOf(key(sessionId)), owner)
    }

    private fun key(sessionId: String): String = "gateway:refresh_lock:$sessionId"

    companion object {

        /**
         * lock을 쥔 gateway가 멈췄을 때 풀리는 시간.
         *
         * lock을 쥔 요청이 하는 일(토큰 읽기, 재발급, 토큰 저장)의 제한 시간을 더한 9초보다 짧으면 두 요청이 같은 refresh token을 써서 로그인이 풀린다.
         */
        internal val LOCK_TTL: Duration = Duration.ofSeconds(20)

        private val RELEASE_SCRIPT = DefaultRedisScript(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) end return 0",
            Long::class.java
        )
    }
}
