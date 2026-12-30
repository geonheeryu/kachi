package me.rgunny.kachi.gateway.adapter.outbound.session

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.adapter.session.UserLoginCodec
import me.rgunny.kachi.gateway.application.port.outbound.session.LoginSessionPort
import me.rgunny.kachi.gateway.domain.LoginTokens
import me.rgunny.kachi.gateway.fixture.UserLoginFixture
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import me.rgunny.kachi.gateway.support.RedisInspector
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.session.Session
import org.springframework.session.SessionRepository

class LoginSessionRedisAdapterIntegrationTest : GatewayIntegrationTest() {

    @Autowired
    private lateinit var adapter: LoginSessionPort

    @Autowired
    private lateinit var sessionRepository: SessionRepository<out Session>

    @Autowired
    private lateinit var redis: RedisInspector

    private val refreshed = UserLoginFixture.login().refreshed(LoginTokens("access-2", UserLoginFixture.EXPIRES_AT, "refresh-2"))

    @Test
    fun `Spring Session이 저장한 로그인을 읽고, 바꾼 로그인을 Spring Session이 읽는다`() {
        val id = createSession()
        assertEquals("refresh-1", adapter.find(id)?.tokens?.refreshToken)

        assertTrue(adapter.replace(id, refreshed))

        assertEquals("refresh-2", adapter.find(id)?.tokens?.refreshToken)
        assertEquals(
            UserLoginCodec.encode(refreshed),
            sessionRepository.findById(id)?.getAttribute<String>(UserLoginCodec.ATTRIBUTE)
        )
    }

    @Test
    fun `세션을 지우면서 마지막 로그인을 돌려주고, 지운 세션은 되살리지 않는다`() {
        val id = createSession()
        adapter.replace(id, refreshed)

        assertEquals("refresh-2", adapter.remove(id)?.tokens?.refreshToken)

        assertFalse(adapter.replace(id, refreshed))
        assertFalse(redis.template.hasKey("gateway:session:sessions:$id"))
        assertNull(adapter.find(id))
        assertNull(adapter.remove(id))
    }

    private fun createSession(): String = createSession(sessionRepository)

    private fun <S : Session> createSession(repository: SessionRepository<S>): String {
        val session = repository.createSession()
        session.setAttribute(UserLoginCodec.ATTRIBUTE, UserLoginCodec.encode(UserLoginFixture.login()))
        repository.save(session)

        return session.id
    }
}
