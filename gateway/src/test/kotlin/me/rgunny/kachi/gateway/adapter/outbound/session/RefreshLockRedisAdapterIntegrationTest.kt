package me.rgunny.kachi.gateway.adapter.outbound.session

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.redis.core.StringRedisTemplate

class RefreshLockRedisAdapterIntegrationTest : GatewayIntegrationTest() {

    @Autowired
    private lateinit var adapter: RefreshLockRedisAdapter

    @Autowired
    private lateinit var redisTemplate: StringRedisTemplate

    @AfterEach
    fun deleteLock() {
        redisTemplate.delete(KEY)
    }

    @Test
    fun `lock은 한 번에 한 요청만 얻고 10초 안에 스스로 풀린다`() {
        assertNotNull(adapter.tryAcquire(SESSION))

        assertNull(adapter.tryAcquire(SESSION))
        val ttl = Duration.ofSeconds(redisTemplate.getExpire(KEY))
        assertTrue(ttl > Duration.ofSeconds(5) && ttl <= Duration.ofSeconds(10), "ttl=$ttl")
    }

    @Test
    fun `자기가 얻은 lock만 푼다`() {
        val expired = assertNotNull(adapter.tryAcquire(SESSION))
        redisTemplate.delete(KEY)
        val owner = assertNotNull(adapter.tryAcquire(SESSION))

        adapter.release(SESSION, expired)
        assertEquals(owner, redisTemplate.opsForValue().get(KEY))

        adapter.release(SESSION, owner)
        assertNotNull(adapter.tryAcquire(SESSION))
    }

    private companion object {
        const val SESSION = "session-1"
        const val KEY = "gateway:refresh_lock:session-1"
    }
}
