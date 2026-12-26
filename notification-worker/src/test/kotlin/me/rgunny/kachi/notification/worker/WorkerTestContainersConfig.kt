package me.rgunny.kachi.notification.worker

import me.rgunny.kachi.notification.worker.support.TestKafkaContainer
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.containers.GenericContainer
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.mongodb.MongoDBContainer
import org.testcontainers.utility.DockerImageName

/**
 * 전체 컨텍스트 통합 테스트가 쓰는 인프라 컨테이너.
 */
@TestConfiguration(proxyBeanMethods = false)
class WorkerTestContainersConfig {

    @Bean
    @ServiceConnection
    fun mongoContainer(): MongoDBContainer {
        return MongoDBContainer("mongo:7.0").withReplicaSet()
    }

    @Bean
    @ServiceConnection(name = "redis")
    fun redisContainer(): GenericContainer<*> {
        return GenericContainer(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379)
    }

    @Bean
    @ServiceConnection
    fun kafkaContainer(): KafkaContainer {
        return TestKafkaContainer("apache/kafka:3.9.1")
    }
}
