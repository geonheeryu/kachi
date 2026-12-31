package me.rgunny.kachi.story

import me.rgunny.kachi.story.adapter.outbound.tei.TeiHttpClient
import me.rgunny.kachi.story.config.CandidateIndexProperties
import me.rgunny.kachi.story.config.InferenceProperties
import me.rgunny.kachi.story.support.TeiInfoJson
import me.rgunny.kachi.story.support.TestKafkaContainer
import me.rgunny.kachi.story.support.TestStubResponse
import me.rgunny.kachi.story.support.TestStubServer
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.mongodb.MongoDBContainer
import org.testcontainers.qdrant.QdrantContainer

/**
 * 전체 컨텍스트 통합 테스트가 쓰는 인프라 컨테이너와 추론 서버 stub.
 */
@TestConfiguration(proxyBeanMethods = false)
class StoryServiceTestContainersConfig {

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

    @Bean
    fun qdrantContainer(): QdrantContainer {
        // 로컬 compose와 같은 이미지
        return QdrantContainer("qdrant/qdrant:v1.19.1")
    }

    /** test yaml의 자리표시 주소를 컨테이너 주소로 바꾸는 registrar를 만드는 함수. */
    @Bean
    fun qdrantContainerProperties(qdrantContainer: QdrantContainer): DynamicPropertyRegistrar {
        return DynamicPropertyRegistrar { registry ->
            registry.add("${CandidateIndexProperties.PREFIX}.host") { qdrantContainer.host }
            registry.add("${CandidateIndexProperties.PREFIX}.grpc-port") { qdrantContainer.grpcPort }
        }
    }

    @Bean
    fun teiEmbeddingStub(): TestStubServer {
        return TestStubServer().apply {
            respond(TeiHttpClient.INFO_PATH, TestStubResponse(statusCode = 200, body = TeiInfoJson.EMBEDDING))
        }
    }

    @Bean
    fun teiRerankerStub(): TestStubServer {
        return TestStubServer().apply {
            respond(TeiHttpClient.INFO_PATH, TestStubResponse(statusCode = 200, body = TeiInfoJson.RERANKER))
        }
    }

    /** test yaml의 자리표시 주소를 stub 주소로 바꾸는 registrar를 만드는 함수. */
    @Bean
    fun teiStubProperties(
        @Qualifier("teiEmbeddingStub") embeddingStub: TestStubServer,
        @Qualifier("teiRerankerStub") rerankerStub: TestStubServer
    ): DynamicPropertyRegistrar {
        return DynamicPropertyRegistrar { registry ->
            registry.add("${InferenceProperties.PREFIX}.embedding.base-url") { embeddingStub.baseUrl }
            registry.add("${InferenceProperties.PREFIX}.judge.base-url") { rerankerStub.baseUrl }
        }
    }
}
