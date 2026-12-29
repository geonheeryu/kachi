package me.rgunny.kachi.user.adapter.outbound.auth

import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredLoginCode
import me.rgunny.kachi.user.domain.UserId
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.StringRedisTemplate
import org.testcontainers.containers.GenericContainer
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@DisplayName("LoginCodeRedisAdapter 통합 테스트")
class LoginCodeRedisAdapterIntegrationTest {
    private val redisTemplate = StringRedisTemplate(connectionFactory)
    private val adapter = LoginCodeRedisAdapter(redisTemplate)
    private val loginCode = StoredLoginCode(UserId.newId(), "browser-key-hash")

    @AfterEach
    fun flushRedis() {
        redisTemplate.connectionFactory?.connection?.serverCommands()?.flushDb()
    }

    @Test
    @DisplayName("저장한 코드는 한 번만 쓸 수 있다")
    fun consumeOnce() {
        adapter.save("code-1", loginCode, TTL)

        assertEquals(loginCode, adapter.consume("code-1"))
        assertNull(adapter.consume("code-1"))
    }

    @Test
    @DisplayName("없는 코드는 null을 돌려준다")
    fun returnNullForUnknownCode() {
        assertNull(adapter.consume("unknown"))
    }

    @Test
    @DisplayName("코드를 정한 시간 동안만 보관한다")
    fun saveWithTtl() {
        adapter.save("code-1", loginCode, TTL)

        val remaining = redisTemplate.getExpire("login_code:code-1", TimeUnit.MILLISECONDS)
        assertTrue(remaining in 1..TTL.toMillis())
    }

    @Test
    @DisplayName("같은 코드를 동시에 써도 한 요청만 값을 받는다")
    fun consumeConcurrently() {
        adapter.save("code-1", loginCode, TTL)
        val barrier = CyclicBarrier(CONSUMERS)

        val results = Executors.newFixedThreadPool(CONSUMERS).use { executor ->
            executor.invokeAll(
                List(CONSUMERS) {
                    Callable {
                        barrier.await(10, TimeUnit.SECONDS)
                        adapter.consume("code-1")
                    }
                }
            ).map { it.get() }
        }

        assertEquals(listOf(loginCode), results.filterNotNull())
    }

    companion object {
        private const val REDIS_PORT = 6379
        private const val CONSUMERS = 8
        private val TTL = Duration.ofSeconds(60)

        private val redisContainer = GenericContainer("redis:7-alpine")
            .withExposedPorts(REDIS_PORT)

        private lateinit var connectionFactory: LettuceConnectionFactory

        @JvmStatic
        @BeforeAll
        fun startRedis() {
            redisContainer.start()
            connectionFactory = LettuceConnectionFactory(
                RedisStandaloneConfiguration(
                    redisContainer.host,
                    redisContainer.getMappedPort(REDIS_PORT)
                )
            )
            connectionFactory.afterPropertiesSet()
        }

        @JvmStatic
        @AfterAll
        fun stopRedis() {
            connectionFactory.destroy()
            redisContainer.stop()
        }
    }
}
