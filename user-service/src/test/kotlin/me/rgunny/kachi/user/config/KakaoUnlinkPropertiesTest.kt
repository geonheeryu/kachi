package me.rgunny.kachi.user.config

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.context.properties.bind.BindException
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.MutablePropertySources
import org.springframework.core.io.ClassPathResource
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

@DisplayName("KakaoUnlinkProperties")
class KakaoUnlinkPropertiesTest {

    @Test
    @DisplayName("KAKAO_ADMIN_KEY와 application.yaml의 접속 설정을 바인딩한다")
    fun bindSettings() {
        val properties = bind(mapOf("KAKAO_ADMIN_KEY" to "test-kakao-admin-key"))

        assertEquals("test-kakao-admin-key", properties.adminKey)
        assertEquals("https://kapi.kakao.com", properties.baseUrl)
        assertEquals(Duration.ofSeconds(3), properties.connectTimeout)
        assertEquals(Duration.ofSeconds(5), properties.readTimeout)
    }

    @Test
    @DisplayName("KAKAO_ADMIN_KEY가 없으면 바인딩에 실패한다")
    fun rejectMissingAdminKey() {
        assertFailsWith<BindException> { bind(emptyMap()) }
    }

    @Test
    @DisplayName("KAKAO_ADMIN_KEY가 비어 있으면 바인딩에 실패한다")
    fun rejectEmptyAdminKey() {
        assertFailsWith<BindException> { bind(mapOf("KAKAO_ADMIN_KEY" to "")) }
    }

    @ParameterizedTest
    @ValueSource(strings = [" ", "key with space", "secret\r", "비밀 값"])
    @DisplayName("HTTP 헤더에 넣을 수 없는 어드민 키를 거부하고, 예외에 값을 적지 않는다")
    fun rejectKeyUnusableInHeader(adminKey: String) {
        val failure = assertFailsWith<BindException> { bind(mapOf("KAKAO_ADMIN_KEY" to adminKey)) }

        if (adminKey.isNotBlank()) {
            assertFalse(adminKey in failure.stackTraceToString())
        }
    }

    /** [variables]를 유일한 환경변수 출처로 두고 `application.yaml`을 바인딩하는 함수. */
    private fun bind(variables: Map<String, Any>): KakaoUnlinkProperties {
        val sources = MutablePropertySources()
        sources.addFirst(MapPropertySource("variables", variables))
        YamlPropertySourceLoader().load("application", ClassPathResource("application.yaml")).forEach { sources.addLast(it) }

        return Binder(ConfigurationPropertySources.from(sources), PropertySourcesPlaceholdersResolver(sources))
            .bind("kachi.user.kakao-unlink", Bindable.of(KakaoUnlinkProperties::class.java))
            .get()
    }
}
