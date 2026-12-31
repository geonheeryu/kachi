package me.rgunny.kachi.gateway.adapter.outbound.session

import me.rgunny.kachi.gateway.adapter.session.SessionValueSerializer
import me.rgunny.kachi.gateway.adapter.session.UserLoginCodec
import me.rgunny.kachi.gateway.application.port.outbound.session.LoginSessionPort
import me.rgunny.kachi.gateway.domain.UserLogin
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript

/**
 * Spring Session이 Redis에 저장한 세션의 로그인을 직접 읽고 바꾸는 어댑터.
 *
 * Spring Session의 저장은 세션이 있는지 보는 명령과 쓰는 명령이 나뉘어 있어, 그 사이에 지워진 세션을 되살린다.
 */
class LoginSessionRedisAdapter(
    private val redisTemplate: StringRedisTemplate,
    private val keyPrefix: String
) : LoginSessionPort {

    private val serializer = SessionValueSerializer()

    override fun find(sessionId: String): UserLogin? {
        return redisTemplate.opsForHash<String, String>().get(key(sessionId), LOGIN_FIELD)?.let(::decode)
    }

    override fun replace(sessionId: String, login: UserLogin): Boolean {
        return redisTemplate.execute(REPLACE_SCRIPT, listOf(key(sessionId)), LOGIN_FIELD, encode(login)) == 1L
    }

    override fun remove(sessionId: String): UserLogin? {
        return redisTemplate.execute(REMOVE_SCRIPT, listOf(key(sessionId)), LOGIN_FIELD)?.let(::decode)
    }

    private fun key(sessionId: String): String = "$keyPrefix$sessionId"

    private fun encode(login: UserLogin): String {
        return serializer.serialize(UserLoginCodec.encode(login)).decodeToString()
    }

    private fun decode(value: String): UserLogin {
        return UserLoginCodec.decode(serializer.deserialize(value.toByteArray()) as String)
    }

    private companion object {

        /** Spring Session이 세션 속성을 저장하는 hash field의 이름. */
        const val LOGIN_FIELD = "sessionAttr:${UserLoginCodec.ATTRIBUTE}"

        val REPLACE_SCRIPT = DefaultRedisScript(
            """
            if redis.call('HEXISTS', KEYS[1], ARGV[1]) == 0 then
                return 0
            end
            redis.call('HSET', KEYS[1], ARGV[1], ARGV[2])
            return 1
            """.trimIndent(),
            Long::class.java
        )

        val REMOVE_SCRIPT = DefaultRedisScript(
            """
            local login = redis.call('HGET', KEYS[1], ARGV[1])
            redis.call('DEL', KEYS[1])
            return login
            """.trimIndent(),
            String::class.java
        )
    }
}
