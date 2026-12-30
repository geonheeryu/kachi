package me.rgunny.kachi.e2e

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.e2e.support.KachiCluster
import me.rgunny.kachi.e2e.support.KachiInfrastructure
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RedisAccountE2ETest {
    private lateinit var infrastructure: KachiInfrastructure

    @BeforeAll
    fun connectCluster() {
        infrastructure = KachiCluster.shared().infrastructure
    }

    @Test
    @DisplayName("계정은 자기 key를 읽고 쓰고 지운다")
    fun accountsUseTheirOwnKeys() {
        for ((account, keys) in OWN_KEYS) {
            for (key in keys) {
                assertAllowed(account, "SET", key, "1", "NX", "PX", "1000")
                assertAllowed(account, "GET", key)
                assertAllowed(account, "DEL", key)
            }
        }
        assertAllowed("user-service", "EXISTS", "refresh_token:u:t")
        assertAllowed("user-service", "GETDEL", "login_code:c")
        assertAllowed("user-service", "EVALSHA", "sha", "2", "refresh_token:u:old", "refresh_token:u:new")
        assertAllowed("user-service", "EVAL", "return 1", "2", "refresh_token:u:old", "refresh_token:u:new")
        assertAllowed("gateway", "EXISTS", "gateway:session:sessions:s")
        assertAllowed("gateway", "HGETALL", "gateway:session:sessions:s")
    }

    @Test
    @DisplayName("다른 서비스의 key는 읽지도 쓰지도 못하고, 로그인 세션은 gateway의 계정만 읽는다")
    fun accountsCannotTouchOtherKeys() {
        for (account in OWN_KEYS.keys) {
            for (key in OWN_KEYS.filterKeys { it != account }.values.flatten()) {
                assertDenied(account, "GET", key)
                assertDenied(account, "SET", key, "1")
                assertDenied(account, "EXISTS", key)
            }
        }
    }

    @Test
    @DisplayName("스크립트 안에서도 다른 서비스의 key를 읽지 못한다")
    fun scriptsCannotTouchOtherKeys() {
        val answer = infrastructure.redisReply(
            "user-service", KachiInfrastructure.USER_SERVICE_REDIS_PASSWORD,
            "EVAL", "return redis.call('GET', 'gateway:session:sessions:s')", "1", "refresh_token:u:t"
        )

        assertTrue("No permissions to access a key" in answer, answer)
    }

    @Test
    @DisplayName("key의 이름을 훑거나 다른 연결의 명령을 엿보거나 설정을 바꾸지 못한다")
    fun accountsCannotListKeys() {
        for (account in OWN_KEYS.keys) {
            assertDenied(account, "SCAN", "0")
            assertDenied(account, "KEYS", "*")
            assertDenied(account, "RANDOMKEY")
            assertDenied(account, "MONITOR")
            assertDenied(account, "PSUBSCRIBE", "*")
            assertDenied(account, "CONFIG", "GET", "requirepass")
            assertDenied(account, "ACL", "LIST")
            assertDenied(account, "FLUSHALL")
        }
    }

    private fun assertAllowed(account: String, vararg command: String) {
        assertEquals("OK", infrastructure.redisPermission(account, *command), "$account ${command.joinToString(" ")}")
    }

    private fun assertDenied(account: String, vararg command: String) {
        val answer = infrastructure.redisPermission(account, *command)
        assertTrue("no permissions" in answer.lowercase(), "$account ${command.joinToString(" ")}: $answer")
    }

    private companion object {
        val OWN_KEYS = mapOf(
            "gateway" to listOf("gateway:session:sessions:s", "gateway:refresh_lock:s"),
            "user-service" to listOf("login_code:c", "refresh_token:u:t"),
            "notification-service" to listOf("notification:request:r"),
            "notification-worker" to listOf(
                "notification:dispatch:n",
                "notification:sent:r",
                "notification:vendor-idempotency:n",
                "notification:recipient:u:SLACK"
            )
        )
    }
}
