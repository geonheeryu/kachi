package me.rgunny.kachi.notification.worker.adapter.outbound.idempotency

import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.worker.adapter.outbound.recipient.RedisTestContainersConfig
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.redis.test.autoconfigure.DataRedisTest
import org.springframework.context.annotation.Import
import org.springframework.data.redis.RedisConnectionFailureException
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.test.context.ActiveProfiles
import java.net.ServerSocket
import java.time.Duration
import java.util.UUID
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@ActiveProfiles("test")
@DataRedisTest
@Import(RedisTestContainersConfig::class)
@DisplayName("RedisNotificationDeduplicationAdapter 통합")
class RedisNotificationDeduplicationAdapterIntegrationTest {

    @Autowired
    private lateinit var redisTemplate: ReactiveStringRedisTemplate

    @Test
    @DisplayName("잡은 마커는 남아 있고, 조회해도 풀리거나 TTL이 늘지 않는다")
    fun heldAfterAcquire() = runBlocking {
        val adapter = adapter()
        val key = key()
        assertTrue(adapter.acquire(key, TTL))

        assertTrue(adapter.isHeld(key))

        assertTrue(adapter.isHeld(key))
        assertFalse(adapter.acquire(key, TTL))
        val remaining = redisTemplate.getExpire(key).awaitSingle()
        assertTrue(remaining > Duration.ZERO && remaining <= TTL, "ttl=$remaining")
    }

    @Test
    @DisplayName("잡은 적 없는 마커는 없다고 답하고, 조회가 마커를 만들지 않는다")
    fun notHeldWhenNeverAcquired() = runBlocking {
        val adapter = adapter()
        val key = key()

        assertFalse(adapter.isHeld(key))

        assertTrue(adapter.acquire(key, TTL))
    }

    @Test
    @DisplayName("푼 마커는 없다고 답한다")
    fun notHeldAfterRelease() = runBlocking {
        val adapter = adapter()
        val key = key()
        adapter.acquire(key, TTL)

        adapter.release(key)

        assertFalse(adapter.isHeld(key))
    }

    @Test
    @DisplayName("Redis에 연결하지 못하면 없다고 답하지 않고 예외를 던진다")
    fun failWhenRedisUnavailable() {
        val factory = LettuceConnectionFactory("localhost", unusedPort()).apply {
            afterPropertiesSet()
            start()
        }
        try {
            val adapter = RedisNotificationDeduplicationAdapter(ReactiveStringRedisTemplate(factory))

            assertFailsWith<RedisConnectionFailureException> {
                runBlocking { adapter.isHeld(key()) }
            }
        } finally {
            factory.destroy()
        }
    }

    private fun adapter(): RedisNotificationDeduplicationAdapter {
        return RedisNotificationDeduplicationAdapter(redisTemplate)
    }

    private fun key(): String = "notification:sent:${UUID.randomUUID()}"

    private fun unusedPort(): Int = ServerSocket(0).use { it.localPort }

    private companion object {
        val TTL: Duration = Duration.ofMinutes(5)
    }
}
