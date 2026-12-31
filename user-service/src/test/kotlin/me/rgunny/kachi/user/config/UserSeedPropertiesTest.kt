package me.rgunny.kachi.user.config

import me.rgunny.kachi.user.domain.SubscriptionChannel
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.MutablePropertySources
import org.springframework.core.io.ClassPathResource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * [UserSeedProperties]와 [SeedChannelAddressProperties]의 기본값, 주소 정규화, `application-local.yaml`의 환경변수 연결을 보는 단위 테스트.
 */
@DisplayName("UserSeedProperties")
class UserSeedPropertiesTest {

    @ParameterizedTest
    @EnumSource(SubscriptionChannel::class)
    @DisplayName("설정이 없으면 모든 채널의 구독자 주소와 관리자 주소가 null이다")
    fun defaultIsNull(channel: SubscriptionChannel) {
        val properties = UserSeedProperties()

        assertNull(properties.subscriberAddresses.of(channel))
        assertNull(properties.adminAddresses.of(channel))
    }

    @Test
    @DisplayName("공백뿐인 값은 null이고 앞뒤 공백은 잘라 돌려준다")
    fun blankIsNullAndTrimmed() {
        val addresses = SeedChannelAddressProperties(
            slack = "  https://hooks.slack.com/services/T/B/X  ",
            discord = "   ",
            telegram = "123456"
        )

        assertEquals("https://hooks.slack.com/services/T/B/X", addresses.of(SubscriptionChannel.SLACK))
        assertNull(addresses.of(SubscriptionChannel.DISCORD))
        assertEquals("123456", addresses.of(SubscriptionChannel.TELEGRAM))
    }

    @Test
    @DisplayName("구독자 주소와 관리자 주소는 각자의 값을 돌려준다")
    fun subscriberAndAdminValuesAreIndependent() {
        val properties = UserSeedProperties(
            subscriberAddresses = SeedChannelAddressProperties(slack = "https://hooks.slack.com/services/T/B/subscriber"),
            adminAddresses = SeedChannelAddressProperties(telegram = "123456")
        )

        assertEquals("https://hooks.slack.com/services/T/B/subscriber", properties.subscriberAddresses.of(SubscriptionChannel.SLACK))
        assertNull(properties.subscriberAddresses.of(SubscriptionChannel.TELEGRAM))
        assertNull(properties.adminAddresses.of(SubscriptionChannel.SLACK))
        assertEquals("123456", properties.adminAddresses.of(SubscriptionChannel.TELEGRAM))
    }

    @Test
    @DisplayName("application-local.yaml은 구독자 주소를 KACHI_SUBSCRIBER_*에서, 관리자 주소를 KACHI_ADMIN_*에서 읽는다")
    fun bindSeedAddressesFromEnvironment() {
        val properties = bindLocalSeed(
            mapOf(
                "KACHI_SUBSCRIBER_SLACK_WEBHOOK_URL" to "https://hooks.slack.com/services/T/B/subscriber",
                "KACHI_SUBSCRIBER_DISCORD_WEBHOOK_URL" to "https://discord.com/api/webhooks/1/subscriber",
                "KACHI_SUBSCRIBER_TELEGRAM_CHAT_ID" to "111111",
                "KACHI_ADMIN_SLACK_WEBHOOK_URL" to "https://hooks.slack.com/services/T/B/admin",
                "KACHI_ADMIN_DISCORD_WEBHOOK_URL" to "https://discord.com/api/webhooks/2/admin",
                "KACHI_ADMIN_TELEGRAM_CHAT_ID" to "222222"
            )
        )

        assertEquals(
            mapOf(
                SubscriptionChannel.SLACK to "https://hooks.slack.com/services/T/B/subscriber",
                SubscriptionChannel.DISCORD to "https://discord.com/api/webhooks/1/subscriber",
                SubscriptionChannel.TELEGRAM to "111111"
            ),
            addressesOf(properties.subscriberAddresses)
        )
        assertEquals(
            mapOf(
                SubscriptionChannel.SLACK to "https://hooks.slack.com/services/T/B/admin",
                SubscriptionChannel.DISCORD to "https://discord.com/api/webhooks/2/admin",
                SubscriptionChannel.TELEGRAM to "222222"
            ),
            addressesOf(properties.adminAddresses)
        )
    }

    @Test
    @DisplayName("수신 주소가 주소 설정과 전체 설정의 문자열에 나오지 않는다")
    fun hideAddresses() {
        val addresses = SeedChannelAddressProperties(slack = ADDRESS, discord = ADDRESS, telegram = ADDRESS)
        val properties = UserSeedProperties(subscriberAddresses = addresses, adminAddresses = addresses)

        assertFalse(addresses.toString().contains(ADDRESS))
        assertFalse(properties.toString().contains(ADDRESS))
    }

    @ParameterizedTest
    @EnumSource(SubscriptionChannel::class)
    @DisplayName("application-local.yaml은 환경변수가 없으면 두 사용자의 주소를 비운다")
    fun bindEmptySeedAddressesWithoutEnvironment(channel: SubscriptionChannel) {
        val properties = bindLocalSeed(emptyMap())

        assertNull(properties.subscriberAddresses.of(channel))
        assertNull(properties.adminAddresses.of(channel))
    }

    private fun addressesOf(properties: SeedChannelAddressProperties): Map<SubscriptionChannel, String?> {
        return SubscriptionChannel.entries.associateWith { properties.of(it) }
    }

    /** [variables]를 유일한 환경변수 출처로 두고 `application-local.yaml`의 `kachi.user.seed`를 바인딩하는 함수. */
    private fun bindLocalSeed(variables: Map<String, Any>): UserSeedProperties {
        val sources = MutablePropertySources()
        sources.addFirst(MapPropertySource("variables", variables))
        YamlPropertySourceLoader().load("application-local", ClassPathResource("application-local.yaml"))
            .forEach { sources.addLast(it) }

        return Binder(ConfigurationPropertySources.from(sources), PropertySourcesPlaceholdersResolver(sources))
            .bind("kachi.user.seed", Bindable.of(UserSeedProperties::class.java))
            .orElseGet { UserSeedProperties() }
    }

    private companion object {
        const val ADDRESS = "address-value"
    }
}
