package me.rgunny.kachi.user.adapter.outbound.auth

import java.time.Duration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredAdminRefreshToken
import me.rgunny.kachi.user.application.token.StoredRefreshToken
import me.rgunny.kachi.user.config.RedisScriptConfig
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.StringRedisTemplate
import org.testcontainers.containers.GenericContainer

@DisplayName("AdminRefreshTokenRedisAdapter 통합 테스트")
class AdminRefreshTokenRedisAdapterIntegrationTest {

    private val now = UserTestFixture.NOW
    private val adminId = UserId.newId()
    private val redisTemplate = StringRedisTemplate(connectionFactory)
    private val script = RedisScriptConfig().rotateRefreshTokenScript()
    private val adminTokens = AdminRefreshTokenRedisAdapter(redisTemplate, script, UserTestFixture.CLOCK)
    private val userTokens = RefreshTokenRedisAdapter(redisTemplate, script, UserTestFixture.CLOCK)

    @AfterEach
    fun flushRedis() {
        redisTemplate.connectionFactory?.connection?.serverCommands()?.flushDb()
    }

    @Test
    @DisplayName("저장한 버전을 그대로 읽는다")
    fun findLoginVersion() {
        adminTokens.save(token("first", loginVersion = 3))
        assertEquals(3, adminTokens.findLoginVersion(adminId, "first"))

        assertTrue(adminTokens.rotate("first", token("second", loginVersion = 3)))
        assertEquals(3, adminTokens.findLoginVersion(adminId, "second"))
        assertNull(adminTokens.findLoginVersion(adminId, "first"))
    }

    @Test
    @DisplayName("로그인이 끝나는 시각에 저장소에서 사라진다")
    fun expireAtLoginEnd() {
        adminTokens.save(token("first"))
        assertTtl(LOGIN_DURATION, "first")

        val remaining = Duration.ofHours(2)
        adminTokens.rotate("first", token("second", expiresAt = now.plus(remaining)))
        assertTtl(remaining, "second")
    }

    @Test
    @DisplayName("이미 만료된 토큰은 저장하지 않는다")
    fun skipExpired() {
        adminTokens.save(token("expired", expiresAt = now))

        assertNull(adminTokens.findLoginVersion(adminId, "expired"))
    }

    @Test
    @DisplayName("옛 토큰이 없으면 새 토큰을 저장하지 않는다")
    fun rejectRotationWithoutOldToken() {
        assertFalse(adminTokens.rotate("missing", token("second")))

        assertNull(adminTokens.findLoginVersion(adminId, "second"))
    }

    @Test
    @DisplayName("남은 시간이 1밀리초보다 짧으면 교체하지 않고 옛 토큰을 남긴다")
    fun keepOldTokenWhenExpiring() {
        adminTokens.save(token("first"))

        assertFalse(adminTokens.rotate("first", token("second", expiresAt = now.plusNanos(999_999))))

        assertEquals(LOGIN_VERSION, adminTokens.findLoginVersion(adminId, "first"))
        assertNull(adminTokens.findLoginVersion(adminId, "second"))
    }

    @Test
    @DisplayName("같은 토큰으로 겹친 교체는 하나만 성공한다")
    fun rotateConcurrently() {
        adminTokens.save(token("first"))
        val newIds = List(CONCURRENT_ROTATIONS) { "second-$it" }

        val rotated = Executors.newFixedThreadPool(CONCURRENT_ROTATIONS).use { executor ->
            executor.invokeAll(newIds.map { id -> Callable { adminTokens.rotate("first", token(id)) } }).map { it.get() }
        }

        assertEquals(1, rotated.count { it })
        assertEquals(rotated, newIds.map { adminTokens.findLoginVersion(adminId, it) != null })
    }

    @Test
    @DisplayName("폐기한 토큰은 찾을 수 없다")
    fun revoke() {
        adminTokens.save(token("first"))

        adminTokens.revoke(adminId, "first")

        assertNull(adminTokens.findLoginVersion(adminId, "first"))
    }

    @Test
    @DisplayName("관리자와 사용자의 토큰은 서로의 저장소에서 찾거나 지울 수 없다")
    fun separateFromUserTokens() {
        val userToken = StoredRefreshToken(id = "same", userId = adminId, expiresAt = now.plus(LOGIN_DURATION))

        userTokens.save(userToken)
        assertNull(adminTokens.findLoginVersion(adminId, "same"))
        adminTokens.revoke(adminId, "same")
        assertTrue(userTokens.exists(adminId, "same"))

        userTokens.revoke(adminId, "same")
        adminTokens.save(token("same"))
        assertFalse(userTokens.exists(adminId, "same"))
        userTokens.revoke(adminId, "same")
        assertEquals(LOGIN_VERSION, adminTokens.findLoginVersion(adminId, "same"))
    }

    private fun token(
        id: String,
        loginVersion: Int = LOGIN_VERSION,
        expiresAt: Instant = now.plus(LOGIN_DURATION)
    ): StoredAdminRefreshToken {
        return StoredAdminRefreshToken(id = id, adminId = adminId, loginVersion = loginVersion, expiresAt = expiresAt)
    }

    private fun assertTtl(expected: Duration, tokenId: String) {
        val ttl = redisTemplate.getExpire("refresh_token:admin:${adminId.value}:$tokenId", TimeUnit.MILLISECONDS)

        assertTrue(ttl in expected.minusMinutes(1).toMillis()..expected.toMillis(), "남은 시간 ${ttl}ms")
    }

    private companion object {
        const val REDIS_PORT = 6379
        const val LOGIN_VERSION = 1
        const val CONCURRENT_ROTATIONS = 8
        val LOGIN_DURATION: Duration = Duration.ofHours(12)

        val redisContainer: GenericContainer<*> = GenericContainer("redis:7-alpine").withExposedPorts(REDIS_PORT)

        lateinit var connectionFactory: LettuceConnectionFactory

        @JvmStatic
        @BeforeAll
        fun startRedis() {
            redisContainer.start()
            connectionFactory = LettuceConnectionFactory(
                RedisStandaloneConfiguration(redisContainer.host, redisContainer.getMappedPort(REDIS_PORT))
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
