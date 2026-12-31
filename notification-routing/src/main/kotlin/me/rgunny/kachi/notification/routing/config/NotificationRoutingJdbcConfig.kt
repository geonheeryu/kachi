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
