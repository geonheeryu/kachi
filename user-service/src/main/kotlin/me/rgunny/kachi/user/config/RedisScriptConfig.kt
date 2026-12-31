package me.rgunny.kachi.user.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.io.ClassPathResource
import org.springframework.data.redis.core.script.RedisScript

@Configuration
class RedisScriptConfig {

    /**
     * refresh token의 회전을 원자적으로 실행하는 Lua script를 만드는 함수.
     */
    @Bean
    fun rotateRefreshTokenScript(): RedisScript<Long> {
        return RedisScript.of(
            ClassPathResource(ROTATE_REFRESH_TOKEN_SCRIPT_PATH),
            Long::class.java
        )
    }

    companion object {
        private const val ROTATE_REFRESH_TOKEN_SCRIPT_PATH = "scripts/rotate-refresh-token.lua"
    }
}
