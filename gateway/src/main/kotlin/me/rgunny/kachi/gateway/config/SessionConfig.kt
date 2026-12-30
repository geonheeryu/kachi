package me.rgunny.kachi.gateway.config

import java.time.Duration
import me.rgunny.kachi.gateway.adapter.outbound.session.SpringSessionLoginAdapter
import me.rgunny.kachi.gateway.adapter.session.SessionValueSerializer
import me.rgunny.kachi.gateway.application.port.outbound.session.LoginSessionPort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.serializer.RedisSerializer
import org.springframework.session.Session
import org.springframework.session.SessionRepository
import org.springframework.session.web.http.CookieSerializer
import org.springframework.session.web.http.DefaultCookieSerializer

/**
 * 로그인 세션의 쿠키와 저장 방식.
 */
@Configuration
class SessionConfig {

    @Bean
    fun cookieSerializer(): CookieSerializer {
        return DefaultCookieSerializer().apply {
            setCookieName(SESSION_COOKIE)
            setCookiePath("/")
            setUseSecureCookie(true)
            setUseHttpOnlyCookie(true)
            setSameSite("Strict")
            setCookieMaxAge(COOKIE_MAX_AGE.toSeconds().toInt())
        }
    }

    /**
     * 세션 값의 serializer를 정하는 함수.
     *
     * Spring Session은 이 이름의 bean만 찾고, 없으면 Java 직렬화를 쓴다.
     */
    @Bean
    fun springSessionDefaultRedisSerializer(): RedisSerializer<Any> = SessionValueSerializer()

    @Bean
    fun loginSessionPort(sessionRepository: SessionRepository<out Session>): LoginSessionPort {
        return SpringSessionLoginAdapter(sessionRepository)
    }

    private companion object {

        const val SESSION_COOKIE = "__Host-Http-session"

        /** 브라우저가 받아들이는 가장 긴 값. */
        val COOKIE_MAX_AGE: Duration = Duration.ofDays(400)
    }
}
