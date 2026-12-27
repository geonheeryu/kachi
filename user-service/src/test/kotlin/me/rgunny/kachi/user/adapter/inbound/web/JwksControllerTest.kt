package me.rgunny.kachi.user.adapter.inbound.web

import io.jsonwebtoken.security.Jwks
import me.rgunny.kachi.user.adapter.outbound.auth.JwtKeySet
import me.rgunny.kachi.user.adapter.outbound.auth.TokenPublicKeyJwtAdapter
import me.rgunny.kachi.user.application.service.TokenPublicKeyQueryService
import me.rgunny.kachi.user.config.ApiVersionConfig
import me.rgunny.kachi.user.support.TestRsaKeys
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertEquals

@WebMvcTest(controllers = [JwksController::class])
@AutoConfigureMockMvc(addFilters = false)
@ImportAutoConfiguration(
    SecurityAutoConfiguration::class,
    ServletWebSecurityAutoConfiguration::class,
    SecurityFilterAutoConfiguration::class
)
@Import(ApiVersionConfig::class, TokenPublicKeyQueryService::class, JwksControllerTest.JwtKeySetConfig::class)
@DisplayName("JwksController")
class JwksControllerTest @Autowired constructor(
    private val mockMvc: MockMvc,
    private val jwtKeySet: JwtKeySet
) {

    @Test
    @DisplayName("서명 키와 함께 쓸 키의 공개 키를 JWT 라이브러리가 읽을 수 있는 형식으로 답한다")
    fun getPublicKeys() {
        val body = mockMvc.get("/.well-known/jwks.json")
            .andExpect {
                status { isOk() }
                content { contentTypeCompatibleWith(MediaType.APPLICATION_JSON) }
            }
            .andReturn().response.contentAsString

        val keys = Jwks.setParser().build().parse(body).getKeys()
        assertEquals(setOf(SIGNING.public, ADDITIONAL.public), keys.map { it.toKey() }.toSet())
        assertEquals(jwtKeySet.publicKeys, keys.associate { it.id to it.toKey() })
    }

    @Test
    @DisplayName("응답의 키마다 공개 키의 값만 있다")
    fun hidePrivateKey() {
        val body = mockMvc.get("/.well-known/jwks.json").andReturn().response.contentAsString

        val keys = JsonMapper().readTree(body).get("keys")
        assertEquals(2, keys.size())
        keys.forEach { key -> assertEquals(PUBLIC_FIELDS, key.propertyNames().toSet()) }
    }

    @TestConfiguration(proxyBeanMethods = false)
    class JwtKeySetConfig {

        @Bean
        fun jwtKeySet() = JwtKeySet(TestRsaKeys.privateKeyOf(SIGNING), listOf(TestRsaKeys.publicKeyOf(ADDITIONAL)))

        @Bean
        fun tokenPublicKeyJwtAdapter(jwtKeySet: JwtKeySet) = TokenPublicKeyJwtAdapter(jwtKeySet)
    }

    private companion object {
        val SIGNING = TestRsaKeys.newKeyPair()
        val ADDITIONAL = TestRsaKeys.newKeyPair()
        val PUBLIC_FIELDS = setOf("kty", "use", "alg", "kid", "n", "e")
    }
}
