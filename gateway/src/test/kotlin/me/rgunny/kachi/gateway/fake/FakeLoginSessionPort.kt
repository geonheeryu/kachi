package me.rgunny.kachi.gateway.fake

import java.util.concurrent.ConcurrentHashMap
import me.rgunny.kachi.gateway.application.port.outbound.session.LoginSessionPort
import me.rgunny.kachi.gateway.domain.UserLogin

/**
 * 메모리에 로그인을 두는 [LoginSessionPort]의 대역.
 */
class FakeLoginSessionPort : LoginSessionPort {

    val sessions = ConcurrentHashMap<String, UserLogin>()

    override fun find(sessionId: String): UserLogin? = sessions[sessionId]

    override fun replace(sessionId: String, login: UserLogin): Boolean {
        return sessions.computeIfPresent(sessionId) { _, _ -> login } != null
    }

    override fun remove(sessionId: String): UserLogin? = sessions.remove(sessionId)
}
