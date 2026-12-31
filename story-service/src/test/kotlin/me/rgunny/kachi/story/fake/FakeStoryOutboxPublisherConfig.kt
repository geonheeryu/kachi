package me.rgunny.kachi.story.fake

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean

/**
 * relay를 켠 컨텍스트에 발행 어댑터 자리를 채워 넣는 테스트 설정.
 */
@TestConfiguration(proxyBeanMethods = false)
class FakeStoryOutboxPublisherConfig {

    @Bean
    fun fakeStoryOutboxPublisherPort(): FakeStoryOutboxPublisherPort {
        return FakeStoryOutboxPublisherPort()
    }
}
