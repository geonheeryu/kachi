package me.rgunny.kachi.gateway.fake

import java.util.concurrent.ConcurrentHashMap
import me.rgunny.kachi.gateway.application.port.outbound.session.LoginSessionPort
import me.rgunny.kachi.gateway.domain.LoginTokens

/**
 * 메모리에 토큰을 두는 [LoginSessionPort]의 대역.
 */
class FakeLoginSessionPort : LoginSessionPort {

    val sessions = ConcurrentHashMap<String, LoginTokens>()

    override fun find(sessionId: String): LoginTokens? = sessions[sessionId]

    override fun replace(sessionId: String, tokens: LoginTokens): Boolean {
        return sessions.computeIfPresent(sessionId) { _, _ -> tokens } != null
    }

    override fun remove(sessionId: String): LoginTokens? = sessions.remove(sessionId)
}
