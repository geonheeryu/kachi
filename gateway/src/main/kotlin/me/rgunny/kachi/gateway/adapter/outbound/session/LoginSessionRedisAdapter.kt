package me.rgunny.kachi.gateway.adapter.outbound.session

import me.rgunny.kachi.gateway.adapter.session.LoginTokensCodec
import me.rgunny.kachi.gateway.adapter.session.SessionValueSerializer
import me.rgunny.kachi.gateway.application.port.outbound.session.LoginSessionPort
import me.rgunny.kachi.gateway.domain.LoginTokens
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript

/**
 * Spring Session이 Redis에 저장한 세션의 토큰을 직접 읽고 바꾸는 어댑터.
 *
 * Spring Session의 저장은 세션이 있는지 보는 명령과 쓰는 명령이 나뉘어 있어, 그 사이에 지워진 세션을 되살린다.
 */
class LoginSessionRedisAdapter(
    private val redisTemplate: StringRedisTemplate,
    private val keyPrefix: String
) : LoginSessionPort {

    private val serializer = SessionValueSerializer()

    override fun find(sessionId: String): LoginTokens? {
        return redisTemplate.opsForHash<String, String>().get(key(sessionId), TOKENS_FIELD)?.let(::decode)
    }

    override fun replace(sessionId: String, tokens: LoginTokens): Boolean {
        return redisTemplate.execute(REPLACE_SCRIPT, listOf(key(sessionId)), TOKENS_FIELD, encode(tokens)) == 1L
    }

    override fun remove(sessionId: String): LoginTokens? {
        return redisTemplate.execute(REMOVE_SCRIPT, listOf(key(sessionId)), TOKENS_FIELD)?.let(::decode)
    }

    private fun key(sessionId: String): String = "$keyPrefix$sessionId"

    private fun encode(tokens: LoginTokens): String {
        return serializer.serialize(LoginTokensCodec.encode(tokens)).decodeToString()
    }

    private fun decode(value: String): LoginTokens {
        return LoginTokensCodec.decode(serializer.deserialize(value.toByteArray()) as String)
    }

    private companion object {

        /** Spring Session이 세션 속성을 저장하는 hash field의 이름. */
        const val TOKENS_FIELD = "sessionAttr:${LoginTokensCodec.ATTRIBUTE}"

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
            local tokens = redis.call('HGET', KEYS[1], ARGV[1])
            redis.call('DEL', KEYS[1])
            return tokens
            """.trimIndent(),
            String::class.java
        )
    }
}
