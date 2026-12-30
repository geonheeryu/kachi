package me.rgunny.kachi.notification.service.config

import java.security.MessageDigest
import java.util.HexFormat
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.MutablePropertySources
import org.springframework.core.io.ClassPathResource

@DisplayName("ServiceTokenHashProperties")
class ServiceTokenHashPropertiesTest {

    @Test
    @DisplayName("환경변수에 쉼표로 이은 해시 둘을 읽는다")
    fun bindHashes() {
        val properties = bind(mapOf("KACHI_SERVICE_TOKEN_HASH_NOTIFICATION_REQUEST" to "${hash('a')},${hash('b')}"))

        assertEquals(listOf(hash('a'), hash('b')), properties.notificationRequest)
    }

    @Test
    @DisplayName("해시가 없어도 기동한다")
    fun allowMissingHash() {
        assertEquals(emptyList(), bind(emptyMap()).notificationRequest)
    }

    @Test
    @DisplayName("해시의 형식이 틀리거나 셋이면 거부하고, 받은 값을 메시지에 넣지 않는다")
    fun rejectInvalidHash() {
        listOf(listOf("plain-service-token"), listOf(hash('a').drop(1)), listOf(hash('1'), hash('2'), hash('3'))).forEach { values ->
            val exception = assertFailsWith<IllegalArgumentException> { ServiceTokenHashProperties(values) }

            assertEquals(ServiceTokenHashProperties.INVALID_MESSAGE, exception.message)
            assertFalse(values.first() in exception.message.orEmpty())
        }
    }

    @Test
    @DisplayName("빈 토큰의 해시면 거부한다")
    fun rejectEmptyTokenHash() {
        val emptyTokenHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(ByteArray(0)))

        val exception = assertFailsWith<IllegalArgumentException> { ServiceTokenHashProperties(listOf(emptyTokenHash)) }

        assertEquals(ServiceTokenHashProperties.EMPTY_TOKEN_MESSAGE, exception.message)
    }

    private fun bind(variables: Map<String, Any>): ServiceTokenHashProperties {
        val sources = MutablePropertySources()
        sources.addFirst(MapPropertySource("variables", variables))
        YamlPropertySourceLoader().load("application", ClassPathResource("application.yaml"))
            .forEach { sources.addLast(it) }

        return Binder(ConfigurationPropertySources.from(sources), PropertySourcesPlaceholdersResolver(sources))
            .bind(ServiceTokenHashProperties.PREFIX, Bindable.of(ServiceTokenHashProperties::class.java))
            .get()
    }

    private fun hash(digit: Char): String = digit.toString().repeat(64)
}
