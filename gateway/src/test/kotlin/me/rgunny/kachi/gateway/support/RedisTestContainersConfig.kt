package me.rgunny.kachi.gateway.support

import org.springframework.boot.data.redis.autoconfigure.DataRedisConnectionDetails
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.utility.MountableFile

/**
 * 로그인 세션을 저장할 Redis 컨테이너와 gateway 계정의 접속 정보.
 */
@TestConfiguration(proxyBeanMethods = false)
class RedisTestContainersConfig {

    @Bean
    fun redisContainer(): GenericContainer<*> {
        return GenericContainer(DockerImageName.parse("redis:7.4.12-alpine"))
            // 로컬 compose와 같은 기동 스크립트(서비스마다의 계정)
            .withCopyFileToContainer(MountableFile.forHostPath("../infra/redis/start-with-accounts.sh"), START_SCRIPT)
            .withCreateContainerCmdModifier { it.withEntrypoint("sh", START_SCRIPT) }
            .withCommand("redis-server")
            .withEnv("REDIS_PASSWORD", DEFAULT_PASSWORD)
            .withEnv("GATEWAY_REDIS_PASSWORD", GATEWAY_PASSWORD)
            .withExposedPorts(REDIS_PORT)
    }

    @Bean
    fun redisConnectionDetails(redisContainer: GenericContainer<*>): DataRedisConnectionDetails {
        return object : DataRedisConnectionDetails {
            override fun getUsername(): String = "gateway"
            override fun getPassword(): String = GATEWAY_PASSWORD
            override fun getStandalone(): DataRedisConnectionDetails.Standalone {
                return DataRedisConnectionDetails.Standalone.of(redisContainer.host, redisContainer.getMappedPort(REDIS_PORT))
            }
        }
    }

    @Bean
    fun redisInspector(redisContainer: GenericContainer<*>): RedisInspector {
        return RedisInspector(redisContainer.host, redisContainer.getMappedPort(REDIS_PORT), DEFAULT_PASSWORD)
    }

    private companion object {
        const val START_SCRIPT = "/usr/local/bin/start-with-accounts.sh"
        const val REDIS_PORT = 6379
        const val DEFAULT_PASSWORD = "test-default"
        const val GATEWAY_PASSWORD = "test-gateway"
    }
}
