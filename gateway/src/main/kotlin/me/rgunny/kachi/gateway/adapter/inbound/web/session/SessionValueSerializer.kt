package me.rgunny.kachi.gateway.adapter.inbound.web.session

import org.springframework.data.redis.serializer.RedisSerializer
import org.springframework.data.redis.serializer.SerializationException

/**
 * 세션 값을 종류 한 글자와 문자열로 바꾸는 serializer.
 *
 * Redis의 값을 바꾼 공격자도 문자열과 숫자 말고는 만들게 할 수 없다.
 */
class SessionValueSerializer : RedisSerializer<Any> {

    override fun serialize(value: Any?): ByteArray {
        val text = when (value) {
            null -> ""
            is String -> "s$value"
            is Long -> "l$value"
            is Int -> "i$value"
            else -> throw SerializationException("세션에 넣을 수 없는 타입입니다: ${value.javaClass.name}")
        }

        return text.toByteArray()
    }

    override fun deserialize(bytes: ByteArray?): Any? {
        if (bytes == null || bytes.isEmpty()) {
            return null
        }
        val text = bytes.decodeToString()
        val value = text.substring(1)

        return when (text.first()) {
            's' -> value
            'l' -> value.toLong()
            'i' -> value.toInt()
            else -> throw SerializationException("알 수 없는 세션 값입니다")
        }
    }
}
