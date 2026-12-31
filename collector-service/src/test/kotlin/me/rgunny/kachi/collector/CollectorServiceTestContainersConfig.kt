package me.rgunny.kachi.collector

import me.rgunny.kachi.collector.support.TestKafkaContainer
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.mongodb.MongoDBContainer

/**
 * 전체 컨텍스트 통합 테스트가 쓰는 인프라 컨테이너.
 */
@TestConfiguration(proxyBeanMethods = false)
class CollectorServiceTestContainersConfig {

    @Bean
    @ServiceConnection
    fun mongoContainer(): MongoDBContainer {
        // transaction이 동작하는 replica set
        return MongoDBContainer("mongo:7.0").withReplicaSet()
    }

    @Bean
    @ServiceConnection
    fun kafkaContainer(): KafkaContainer {
        // 로컬 compose와 같은 이미지
        return TestKafkaContainer("apache/kafka:3.9.1")
    }
}
