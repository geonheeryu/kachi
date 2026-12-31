package me.rgunny.kachi.collector.config

import me.rgunny.kachi.collector.adapter.outbound.lock.InMemoryExecutionLockAdapter
import me.rgunny.kachi.collector.adapter.outbound.lock.RoutingExecutionLockAdapter
import me.rgunny.kachi.collector.application.port.outbound.lock.ExecutionLockPort
import me.rgunny.kachi.collector.application.port.outbound.lock.model.ExecutionLockScope
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/**
 * 실행 lock의 범위를 구현에 연결하는 설정.
 */
@Configuration
class ExecutionLockConfig {

    @Bean
    fun executionLockPort(clock: Clock): ExecutionLockPort {
        val inMemoryLock = InMemoryExecutionLockAdapter(clock)

        return RoutingExecutionLockAdapter(
            delegates = mapOf(
                ExecutionLockScope.INSTANCE to inMemoryLock,
                ExecutionLockScope.CLUSTER to inMemoryLock
            )
        )
    }
}
