package me.rgunny.kachi.notification.routing

import me.rgunny.kachi.notification.routing.support.TestKafkaContainer
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.mysql.MySQLContainer

/**
 * 전체 컨텍스트 통합 테스트가 쓰는 인프라 컨테이너.
 * 소비·발행 계약을 실제 broker 위에서 보기 위해 Kafka를 함께 띄운다.
 */
@TestConfiguration(proxyBeanMethods = false)
class RoutingTestContainersConfig {

    @Bean
    @ServiceConnection
    fun mysqlContainer(): MySQLContainer {
        return MySQLContainer("mysql:8.4")
    }

    @Bean
    @ServiceConnection
    fun kafkaContainer(): KafkaContainer {
        return TestKafkaContainer("apache/kafka:3.9.1")
    }
}
