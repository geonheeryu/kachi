package me.rgunny.kachi.user.config

import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceTokenCallers
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/** 서비스 토큰 인증의 설정. */
@Configuration
@EnableConfigurationProperties(ServiceTokenHashProperties::class)
class ServiceTokenConfig {

    @Bean
    fun serviceTokenCallers(properties: ServiceTokenHashProperties): ServiceTokenCallers {
        return ServiceTokenCallers(properties.byCaller())
    }
}
