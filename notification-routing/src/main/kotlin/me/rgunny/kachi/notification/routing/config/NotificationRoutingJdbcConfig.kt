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
 * JDBC를 부르는 쪽이 끝날 때까지 기다리는 Kafka listener 스레드라, 스레드를 기다리는 호출의 수가 listener 스레드 수를 넘지 않는다.
 * HTTP 요청이나 async처럼 부르는 수에 끝이 없는 호출이 생기면 기다리는 호출의 상한이 필요하다(ADR 064).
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
