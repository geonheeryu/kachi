package me.rgunny.kachi.gateway.adapter.outbound.session

import me.rgunny.kachi.gateway.adapter.session.LoginTokensCodec
import me.rgunny.kachi.gateway.application.port.outbound.session.LoginSessionPort
import me.rgunny.kachi.gateway.domain.LoginTokens
import org.springframework.session.Session
import org.springframework.session.SessionRepository

/**
 * Spring Session의 저장소에 있는 토큰을 직접 읽고 바꾸는 어댑터.
 */
class SpringSessionLoginAdapter<S : Session>(
    private val sessionRepository: SessionRepository<S>
) : LoginSessionPort {

    override fun find(sessionId: String): LoginTokens? {
        return sessionRepository.findById(sessionId)
            ?.getAttribute<String>(LoginTokensCodec.ATTRIBUTE)
            ?.let(LoginTokensCodec::decode)
    }

    override fun replace(sessionId: String, tokens: LoginTokens): Boolean {
        val session = sessionRepository.findById(sessionId) ?: return false
        session.setAttribute(LoginTokensCodec.ATTRIBUTE, LoginTokensCodec.encode(tokens))

        return try {
            sessionRepository.save(session)
            true
        } catch (_: IllegalStateException) {
            // 읽은 뒤 저장하기 전에 로그아웃한 세션
            false
        }
    }

    override fun delete(sessionId: String) {
        sessionRepository.deleteById(sessionId)
    }
}
