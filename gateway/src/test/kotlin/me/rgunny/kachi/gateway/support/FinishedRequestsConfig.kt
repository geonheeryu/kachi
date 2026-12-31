package me.rgunny.kachi.gateway.support

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean

/**
 * 끝난 요청의 tag를 모으는 handler를 등록하는 설정.
 */
@TestConfiguration
class FinishedRequestsConfig {

    @Bean
    fun finishedRequests(): FinishedRequests = FinishedRequests()
}
