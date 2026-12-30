package me.rgunny.kachi.gateway.adapter.outbound.session

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.adapter.session.LoginTokensCodec
import me.rgunny.kachi.gateway.application.port.outbound.session.LoginSessionPort
import me.rgunny.kachi.gateway.domain.LoginTokens
import me.rgunny.kachi.gateway.fixture.LoginTokensFixture
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.session.Session
import org.springframework.session.SessionRepository

class LoginSessionRedisAdapterIntegrationTest : GatewayIntegrationTest() {

    @Autowired
    private lateinit var adapter: LoginSessionPort

    @Autowired
    private lateinit var sessionRepository: SessionRepository<out Session>

    @Autowired
    private lateinit var redisTemplate: StringRedisTemplate

    private val refreshed = LoginTokens("access-2", LoginTokensFixture.EXPIRES_AT, "refresh-2")

    @Test
    fun `Spring Session이 저장한 토큰을 읽고, 바꾼 토큰을 Spring Session이 읽는다`() {
        val id = createSession()
        assertEquals("refresh-1", adapter.find(id)?.refreshToken)

        assertTrue(adapter.replace(id, refreshed))

        assertEquals("refresh-2", adapter.find(id)?.refreshToken)
        assertEquals(
            LoginTokensCodec.encode(refreshed),
            sessionRepository.findById(id)?.getAttribute<String>(LoginTokensCodec.ATTRIBUTE)
        )
    }

    @Test
    fun `세션을 지우면서 마지막 토큰을 돌려주고, 지운 세션은 되살리지 않는다`() {
        val id = createSession()
        adapter.replace(id, refreshed)

        assertEquals("refresh-2", adapter.remove(id)?.refreshToken)

        assertFalse(adapter.replace(id, refreshed))
        assertFalse(redisTemplate.hasKey("gateway:session:sessions:$id"))
        assertNull(adapter.find(id))
        assertNull(adapter.remove(id))
    }

    private fun createSession(): String = createSession(sessionRepository)

    private fun <S : Session> createSession(repository: SessionRepository<S>): String {
        val session = repository.createSession()
        session.setAttribute(LoginTokensCodec.ATTRIBUTE, LoginTokensCodec.encode(LoginTokensFixture.tokens()))
        repository.save(session)

        return session.id
    }
}
