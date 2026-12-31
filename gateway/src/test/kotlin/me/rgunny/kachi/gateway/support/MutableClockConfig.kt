package me.rgunny.kachi.gateway.support

import me.rgunny.kachi.gateway.fixture.LoginTokensFixture
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

/**
 * gateway의 시계를 시험이 정한 시각으로 바꾸는 설정.
 */
@TestConfiguration
class MutableClockConfig {

    @Bean
    @Primary
    fun mutableClock(): MutableClock = MutableClock(LoginTokensFixture.NOW)
}
