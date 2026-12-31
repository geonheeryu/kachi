package me.rgunny.kachi.collector.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration
class CollectorApplicationConfig {

    @Bean
    fun clock(): Clock {
        return Clock.systemUTC()
    }
}
