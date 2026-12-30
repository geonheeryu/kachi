package me.rgunny.kachi.user.config

import java.security.MessageDigest
import java.util.HexFormat
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceCaller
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

@DisplayName("ServiceTokenHashProperties")
class ServiceTokenHashPropertiesTest {

    @Test
    @DisplayName("환경변수의 해시를 호출자마다 읽는다")
    fun bindHashes() {
        val hashes = bind(VARIABLES + ("KACHI_SERVICE_TOKEN_HASH_AI" to "${hash('b')},${hash('f')}")).byCaller()

        assertEquals(
            mapOf(
                ServiceCaller.COLLECTOR to listOf(hash('a')),
                ServiceCaller.AI to listOf(hash('b'), hash('f')),
                ServiceCaller.ROUTING to listOf(hash('c')),
                ServiceCaller.WORKER to listOf(hash('d')),
                ServiceCaller.GATEWAY to listOf(hash('9')),
                ServiceCaller.TELEGRAM_BINDING to listOf(hash('e'))
            ),
            hashes
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["COLLECTOR", "AI", "ROUTING", "WORKER", "GATEWAY"])
    @DisplayName("부르는 서비스의 해시가 없으면 기동하지 않는다")
    fun rejectMissingHash(caller: String) {
        assertRejected(ServiceTokenHashProperties.MISSING_MESSAGE, VARIABLES - "KACHI_SERVICE_TOKEN_HASH_$caller")
    }

    @Test
    @DisplayName("Telegram 연결의 해시는 없어도 기동한다")
    fun allowMissingTelegramBindingHash() {
        val hashes = bind(VARIABLES - "KACHI_SERVICE_TOKEN_HASH_TELEGRAM_BINDING").byCaller()

        assertEquals(emptyList(), hashes[ServiceCaller.TELEGRAM_BINDING])
    }

    @Test
    @DisplayName("해시의 형식이 틀리거나 셋이면 기동하지 않고, 받은 값을 메시지에 넣지 않는다")
    fun rejectInvalidHash() {
        listOf("plain-service-token", hash('a').drop(1), listOf('1', '2', '3').joinToString(",", transform = ::hash)).forEach { value ->
            val exception = assertRejected(
                ServiceTokenHashProperties.INVALID_MESSAGE,
                VARIABLES + ("KACHI_SERVICE_TOKEN_HASH_COLLECTOR" to value)
            )

            assertFalse(value in exception.message.orEmpty())
        }
    }

    @Test
    @DisplayName("두 호출자가 같은 해시를 쓰면 기동하지 않는다")
    fun rejectSharedHash() {
        assertRejected(
            ServiceTokenHashProperties.DUPLICATE_MESSAGE,
            VARIABLES + ("KACHI_SERVICE_TOKEN_HASH_AI" to hash('a').uppercase())
        )
    }

    @Test
    @DisplayName("빈 토큰의 해시면 기동하지 않는다")
    fun rejectEmptyTokenHash() {
        val emptyTokenHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(ByteArray(0)))

        assertRejected(
            ServiceTokenHashProperties.EMPTY_TOKEN_MESSAGE,
            VARIABLES + ("KACHI_SERVICE_TOKEN_HASH_WORKER" to emptyTokenHash)
        )
    }

    private fun assertRejected(message: String, variables: Map<String, Any>): Throwable {
        val cause = generateSequence<Throwable>(assertFailsWith<BindException> { bind(variables) }) { it.cause }.last()

        assertEquals(message, cause.message)
        return cause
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

    private companion object {
        val VARIABLES = mapOf(
            "KACHI_SERVICE_TOKEN_HASH_COLLECTOR" to hash('a'),
            "KACHI_SERVICE_TOKEN_HASH_AI" to hash('b'),
            "KACHI_SERVICE_TOKEN_HASH_ROUTING" to hash('c'),
            "KACHI_SERVICE_TOKEN_HASH_WORKER" to hash('d'),
            "KACHI_SERVICE_TOKEN_HASH_GATEWAY" to hash('9'),
            "KACHI_SERVICE_TOKEN_HASH_TELEGRAM_BINDING" to hash('e')
        )

        fun hash(digit: Char): String = digit.toString().repeat(64)
    }
}
