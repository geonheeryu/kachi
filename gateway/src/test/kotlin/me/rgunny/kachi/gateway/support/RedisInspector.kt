package me.rgunny.kachi.gateway.support

import org.springframework.beans.factory.DisposableBean
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.StringRedisTemplate

/**
 * gateway가 저장한 값을 시험이 보고 고치는, 모든 명령을 쓰는 계정의 Redis 연결.
 */
class RedisInspector(host: String, port: Int, password: String) : DisposableBean {

    private val connectionFactory = LettuceConnectionFactory(
        RedisStandaloneConfiguration(host, port).apply { setPassword(password) }
    ).apply { afterPropertiesSet() }

    val template = StringRedisTemplate(connectionFactory)

    fun deleteAll() {
        connectionFactory.connection.use { it.serverCommands().flushDb() }
    }

    override fun destroy() {
        connectionFactory.destroy()
    }
}
