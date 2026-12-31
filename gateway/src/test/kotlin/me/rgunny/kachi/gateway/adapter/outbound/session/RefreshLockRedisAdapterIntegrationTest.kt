package me.rgunny.kachi.gateway.adapter.outbound.session

import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.config.AuthTokenClientConfig
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate

class RefreshLockRedisAdapterIntegrationTest : GatewayIntegrationTest() {

    @Autowired
    private lateinit var adapter: RefreshLockRedisAdapter

    @Autowired
    private lateinit var redisTemplate: StringRedisTemplate

    @Value("\${spring.data.redis.timeout}")
    private lateinit var redisTimeout: Duration

    @AfterEach
    fun deleteLock() {
        redisTemplate.delete(KEY)
    }

    @Test
    fun `lock은 한 번에 한 요청만 얻고 스스로 풀린다`() {
        assertNotNull(adapter.tryAcquire(SESSION))

        assertNull(adapter.tryAcquire(SESSION))
        val ttl = Duration.ofMillis(redisTemplate.getExpire(KEY, TimeUnit.MILLISECONDS))
        assertTrue(ttl > Duration.ZERO && ttl <= RefreshLockRedisAdapter.LOCK_TTL, "ttl=$ttl")
    }

    @Test
    fun `lock은 쥔 요청이 하는 일의 제한 시간을 더한 값의 두 배가 지나야 풀린다`() {
        val refresh = AuthTokenClientConfig.CONNECT_TIMEOUT + AuthTokenClientConfig.READ_TIMEOUT
        val work = redisTimeout + refresh + redisTimeout

        assertTrue(RefreshLockRedisAdapter.LOCK_TTL >= work.multipliedBy(2), "work=$work")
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
