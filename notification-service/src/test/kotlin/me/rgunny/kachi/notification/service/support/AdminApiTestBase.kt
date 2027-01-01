package me.rgunny.kachi.notification.service.support

import java.util.UUID
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.RejectionResponseWriter
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.ServiceTokenEntryPoint
import me.rgunny.kachi.notification.service.adapter.inbound.web.security.UnauthenticatedEntryPoint
import me.rgunny.kachi.notification.service.config.ApiVersionConfig
import me.rgunny.kachi.notification.service.config.SecurityConfig
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.ADMIN_ID
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.security.autoconfigure.web.reactive.ReactiveWebSecurityAutoConfiguration
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.test.web.reactive.server.WebTestClient.RequestHeadersSpec
import tools.jackson.databind.JsonNode

/**
 * 서명한 access token으로 운영 API를 부르는 controller 테스트의 바탕.
 */
@ImportAutoConfiguration(ReactiveWebSecurityAutoConfiguration::class)
@Import(
    ApiVersionConfig::class,
    SecurityConfig::class,
    RejectionResponseWriter::class,
    ServiceTokenEntryPoint::class,
    UnauthenticatedEntryPoint::class,
)
abstract class AdminApiTestBase {

    @Autowired
    protected lateinit var webTestClient: WebTestClient

    protected fun adminToken(subject: String? = ADMIN_ID.toString()): String {
        return issuer.token { claim("role", "ADMIN").subject(subject) }
    }

    protected fun userToken(): String = issuer.token()

    protected fun post(path: String, id: UUID, body: String, expected: HttpStatus, token: String = adminToken()): JsonNode {
        return webTestClient.post()
            .uri(path, id)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(body)
            .send(expected, token)
    }

    protected fun post(path: String, body: String, expected: HttpStatus, token: String = adminToken()): JsonNode {
        return webTestClient.post()
            .uri(path)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(body)
            .send(expected, token)
    }

    protected fun get(path: String, expected: HttpStatus, vararg parameters: Pair<String, String>): JsonNode {
        return webTestClient.get()
            .uri { builder ->
                builder.path(path)
                parameters.forEach { (name, _) -> builder.queryParam(name, "{value}") }
                // 주소에서 공백으로 읽히는 `+`까지 인코딩하는 변수 치환
                builder.build(*parameters.map { it.second }.toTypedArray())
            }
            .send(expected, adminToken())
    }

    private fun RequestHeadersSpec<*>.send(expected: HttpStatus, token: String): JsonNode {
        val body = headers { it.setBearerAuth(token) }
            .exchange()
            .expectStatus().isEqualTo(expected)
            .expectBody(String::class.java)
            .returnResult()
            .responseBody

        return JsonBody.parse(body)
    }

    companion object {
        /** 하위 클래스가 함께 쓰며 테스트 JVM이 끝날 때 닫히는 서버. */
        private val issuer = TestTokenIssuer()

        @JvmStatic
        @DynamicPropertySource
        fun userService(registry: DynamicPropertyRegistry) {
            registry.add("kachi.notification.jwk-set.user-service-base-url") { issuer.baseUrl }
        }
    }
}
