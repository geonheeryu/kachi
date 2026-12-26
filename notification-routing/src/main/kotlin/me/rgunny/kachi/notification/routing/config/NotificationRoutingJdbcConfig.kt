package me.rgunny.kachi.notification.routing.config

import java.util.concurrent.Executors
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import me.rgunny.kachi.notification.routing.adapter.outbound.persistence.JdbcTransactionRunner
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.transaction.support.TransactionTemplate

/**
 * 코루틴에서 JDBC를 부르는 전용 스레드와 트랜잭션 실행기 설정.
 *
 * JDBC를 부르는 것은 Kafka listener 둘이고 한 번에 하나씩 부르므로 스레드를 기다리는 호출이 없다.
 * 동시에 부르는 수가 스레드 수를 넘게 되면 기다리는 호출의 상한이 필요하다(ADR 064).
 */
@Configuration
class NotificationRoutingJdbcConfig {

    @Bean
    fun jdbcDispatcher(
        @Value("\${spring.datasource.hikari.maximum-pool-size}") poolSize: Int,
    ): ExecutorCoroutineDispatcher {
        val threads = Thread.ofPlatform().name("jdbc-", 0).factory()
        return Executors.newFixedThreadPool(poolSize, threads).asCoroutineDispatcher()
    }

    @Bean
    fun jdbcTransactionRunner(
        jdbcDispatcher: ExecutorCoroutineDispatcher,
        transactionTemplate: TransactionTemplate,
    ): JdbcTransactionRunner {
        return JdbcTransactionRunner(jdbcDispatcher, transactionTemplate)
    }
}
