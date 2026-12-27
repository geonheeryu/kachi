package me.rgunny.kachi.user.config

import java.time.Clock
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.user.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.user.adapter.outbound.persistence.binding.ChannelBindingJpaRepository
import me.rgunny.kachi.user.adapter.outbound.persistence.keyword.KeywordJpaRepository
import me.rgunny.kachi.user.adapter.outbound.persistence.subscription.SubscriptionJpaRepository
import me.rgunny.kachi.user.adapter.outbound.persistence.user.UserJpaEntity
import me.rgunny.kachi.user.adapter.outbound.persistence.user.UserJpaRepository
import me.rgunny.kachi.user.application.port.inbound.internal.model.FindSubscriptionRecipientsQuery
import me.rgunny.kachi.user.application.port.inbound.internal.model.FindUsersByRoleQuery
import me.rgunny.kachi.user.application.port.outbound.binding.AddressCipherPort
import me.rgunny.kachi.user.application.port.outbound.binding.ChannelBindingPersistencePort
import me.rgunny.kachi.user.application.port.outbound.keyword.KeywordPersistencePort
import me.rgunny.kachi.user.application.port.outbound.subscription.SubscriptionPersistencePort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.application.service.SubscriptionRecipientQueryService
import me.rgunny.kachi.user.application.service.UserChannelsQueryService
import me.rgunny.kachi.user.domain.ChannelBinding
import me.rgunny.kachi.user.domain.ChannelBindingStatus
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.Subscription
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserRole
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.DefaultApplicationArguments

/**
 * 시드 runner를 실제 저장소 위에서 돌려 구독자와 관리자의 바인딩·구독이 각자의 설정을 따르는지 보는 통합 테스트.
 */
@DisplayName("LocalSeedDataConfig 통합 테스트")
class LocalSeedDataConfigIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var userJpaRepository: UserJpaRepository

    @Autowired
    private lateinit var channelBindingJpaRepository: ChannelBindingJpaRepository

    @Autowired
    private lateinit var keywordJpaRepository: KeywordJpaRepository

    @Autowired
    private lateinit var subscriptionJpaRepository: SubscriptionJpaRepository

    @Autowired
    private lateinit var addressCipherPort: AddressCipherPort

    @Autowired
    private lateinit var userPersistencePort: UserPersistencePort

    @Autowired
    private lateinit var keywordPersistencePort: KeywordPersistencePort

    @Autowired
    private lateinit var subscriptionPersistencePort: SubscriptionPersistencePort

    @Autowired
    private lateinit var channelBindingPersistencePort: ChannelBindingPersistencePort

    @BeforeEach
    fun saveAdmin() {
        val admin = User.registerAdmin(Email.of(ADMIN_EMAIL), Nickname.of("admin"), UserTestFixture.NOW)
        userJpaRepository.save(UserJpaEntity.from(admin))
        flushAndClear()
    }

    @Test
    @DisplayName("구독자는 USER 역할로 설정된 세 채널의 바인딩을 갖고 그 채널들로 시드 키워드 전부를 구독하며, 다시 실행해도 늘지 않는다")
    fun seedSubscriberBindingsAndSubscriptions() {
        runSeed(configured(), UserTestFixture.CLOCK)
        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()

        assertEquals(UserRole.USER, assertNotNull(userJpaRepository.findByEmail(SUBSCRIBER_EMAIL)).role)
        assertTrue(SubscriptionChannel.entries.all { binding(SUBSCRIBER_EMAIL, it).status == ChannelBindingStatus.ACTIVE })
        assertEquals(keywordJpaRepository.findAll().size, subscriptions(SUBSCRIBER_EMAIL).size)
        assertTrue(subscriptions(SUBSCRIBER_EMAIL).all { it.enabled && it.channels == SubscriptionChannel.entries.toSet() })
        assertEquals(2, userJpaRepository.findAll().size)
    }

    @Test
    @DisplayName("관리자는 ADMIN 역할로 설정된 세 채널의 바인딩만 갖고 구독은 없다")
    fun seedAdminBindingsOnly() {
        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()

        assertEquals(UserRole.ADMIN, assertNotNull(userJpaRepository.findByEmail(ADMIN_EMAIL)).role)
        assertEquals(listOf(ADMIN_EMAIL), userJpaRepository.findAllByRole(UserRole.ADMIN).map { it.email })
        assertTrue(SubscriptionChannel.entries.all { binding(ADMIN_EMAIL, it).status == ChannelBindingStatus.ACTIVE })
        assertEquals(0, subscriptionJpaRepository.findAllByUserId(userId(ADMIN_EMAIL)).size)
    }

    @Test
    @DisplayName("구독자 바인딩에는 구독자 주소가, 관리자 바인딩에는 관리자 주소가 들어간다")
    fun keepSubscriberAndAdminBindingsSeparate() {
        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()

        assertEquals(SUBSCRIBER_SLACK, binding(SUBSCRIBER_EMAIL, SubscriptionChannel.SLACK).address?.value)
        assertEquals(SUBSCRIBER_DISCORD, binding(SUBSCRIBER_EMAIL, SubscriptionChannel.DISCORD).address?.value)
        assertEquals(SUBSCRIBER_TELEGRAM, binding(SUBSCRIBER_EMAIL, SubscriptionChannel.TELEGRAM).address?.value)
        assertEquals(ADMIN_SLACK, binding(ADMIN_EMAIL, SubscriptionChannel.SLACK).address?.value)
        assertEquals(ADMIN_DISCORD, binding(ADMIN_EMAIL, SubscriptionChannel.DISCORD).address?.value)
        assertEquals(ADMIN_TELEGRAM, binding(ADMIN_EMAIL, SubscriptionChannel.TELEGRAM).address?.value)
    }

    @Test
    @DisplayName("라우팅이 쓰는 관리자 조회와 키워드 수신자 조회의 결과가 겹치지 않는다")
    fun separateAdminAndKeywordRecipients() {
        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()
        val usersByRole = UserChannelsQueryService(userPersistencePort, channelBindingPersistencePort)
        val keywordRecipients = SubscriptionRecipientQueryService(keywordPersistencePort, subscriptionPersistencePort, channelBindingPersistencePort)

        val adminIds = usersByRole.findUsersByRole(FindUsersByRoleQuery(UserRole.ADMIN))
            .map { it.userId.value }
            .toSet()
        val recipientPage = keywordRecipients.findRecipients(
            FindSubscriptionRecipientsQuery(keywords = SEED_KEYWORDS, cursor = null, limit = FindSubscriptionRecipientsQuery.MAX_LIMIT)
        )
        val recipientIds = recipientPage.recipients.map { it.userId.value }.toSet()

        assertEquals(SEED_KEYWORDS.size, recipientPage.keywords.size)
        assertEquals(setOf(userId(ADMIN_EMAIL)), adminIds)
        assertEquals(setOf(userId(SUBSCRIBER_EMAIL)), recipientIds)
        assertTrue(adminIds.intersect(recipientIds).isEmpty())
    }

    @Test
    @DisplayName("주소가 설정된 채널에만 사용자별 바인딩을 심고 구독자는 그 채널들로만 구독한다")
    fun seedOnlyConfiguredChannels() {
        runSeed(
            properties(
                subscriber = SeedChannelAddressProperties(telegram = SUBSCRIBER_TELEGRAM),
                admin = SeedChannelAddressProperties(slack = ADMIN_SLACK)
            ),
            UserTestFixture.CLOCK
        )
        flushAndClear()

        assertEquals(listOf(SubscriptionChannel.TELEGRAM), channelBindingJpaRepository.findAllByUserId(userId(SUBSCRIBER_EMAIL)).map { it.channel })
        assertEquals(listOf(SubscriptionChannel.SLACK), channelBindingJpaRepository.findAllByUserId(userId(ADMIN_EMAIL)).map { it.channel })
        assertEquals(keywordJpaRepository.findAll().size, subscriptions(SUBSCRIBER_EMAIL).size)
        assertTrue(subscriptions(SUBSCRIBER_EMAIL).all { it.channels == setOf(SubscriptionChannel.TELEGRAM) })
        assertTrue(subscriptions(ADMIN_EMAIL).isEmpty())
    }

    @Test
    @DisplayName("설정된 주소가 없으면 키워드와 구독자만 심고 바인딩과 구독은 심지 않는다")
    fun seedNoBindingWhenNoAddressConfigured() {
        runSeed(UserSeedProperties(), UserTestFixture.CLOCK)
        flushAndClear()

        assertTrue(keywordJpaRepository.findAll().isNotEmpty())
        assertEquals(setOf(SUBSCRIBER_EMAIL, ADMIN_EMAIL), userJpaRepository.findAll().map { it.email }.toSet())
        assertTrue(channelBindingJpaRepository.findAll().isEmpty())
        assertTrue(subscriptionJpaRepository.findAll().isEmpty())
        assertTrue(keywordJpaRepository.findAllWithEnabledSubscription().isEmpty())
    }

    @Test
    @DisplayName("구독자 주소만 비우면 활성 키워드가 없어지고 관리자 바인딩은 ACTIVE로 남는다")
    fun clearOnlySubscriberSide() {
        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()

        runSeed(properties(admin = adminAddresses()), UserTestFixture.CLOCK)
        flushAndClear()

        assertTrue(keywordJpaRepository.findAllWithEnabledSubscription().isEmpty())
        assertTrue(SubscriptionChannel.entries.all { binding(SUBSCRIBER_EMAIL, it).status == ChannelBindingStatus.REVOKED })
        assertTrue(SubscriptionChannel.entries.all { binding(ADMIN_EMAIL, it).status == ChannelBindingStatus.ACTIVE })
        assertEquals(ADMIN_SLACK, binding(ADMIN_EMAIL, SubscriptionChannel.SLACK).address?.value)
    }

    @Test
    @DisplayName("관리자 주소만 비우면 관리자 바인딩만 해지되고 구독자의 바인딩과 구독은 그대로다")
    fun clearOnlyAdminSide() {
        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()
        val later = UserTestFixture.clockAfter(Duration.ofHours(1))

        runSeed(properties(subscriber = subscriberAddresses()), later)
        flushAndClear()

        assertTrue(SubscriptionChannel.entries.all { binding(ADMIN_EMAIL, it).status == ChannelBindingStatus.REVOKED })
        assertTrue(SubscriptionChannel.entries.all { binding(SUBSCRIBER_EMAIL, it).status == ChannelBindingStatus.ACTIVE })
        assertEquals(UserTestFixture.NOW, binding(SUBSCRIBER_EMAIL, SubscriptionChannel.SLACK).boundAt)
        assertEquals(SUBSCRIBER_SLACK, binding(SUBSCRIBER_EMAIL, SubscriptionChannel.SLACK).address?.value)
        assertTrue(subscriptions(SUBSCRIBER_EMAIL).all { it.enabled && it.channels == SubscriptionChannel.entries.toSet() })
        assertEquals(keywordJpaRepository.findAll().size, keywordJpaRepository.findAllWithEnabledSubscription().size)
    }

    @Test
    @DisplayName("주소를 더하고 다시 실행하면 두 사용자 모두 그 채널의 바인딩을 심고, 구독자는 구독 채널에 더한다")
    fun addChannelOnRerun() {
        runSeed(telegramOnly(), UserTestFixture.CLOCK)
        flushAndClear()

        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()

        assertTrue(SubscriptionChannel.entries.all { binding(SUBSCRIBER_EMAIL, it).status == ChannelBindingStatus.ACTIVE })
        assertTrue(SubscriptionChannel.entries.all { binding(ADMIN_EMAIL, it).status == ChannelBindingStatus.ACTIVE })
        assertTrue(subscriptions(SUBSCRIBER_EMAIL).all { it.enabled && it.channels == SubscriptionChannel.entries.toSet() })
        assertTrue(subscriptions(ADMIN_EMAIL).isEmpty())
    }

    @Test
    @DisplayName("주소를 비우고 다시 실행하면 두 사용자 모두 그 채널의 바인딩을 해지하고, 구독자는 구독 채널에서 뺀다")
    fun removeChannelOnRerun() {
        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()

        runSeed(telegramOnly(), UserTestFixture.CLOCK)
        flushAndClear()

        listOf(SUBSCRIBER_EMAIL, ADMIN_EMAIL).forEach { email ->
            assertEquals(ChannelBindingStatus.REVOKED, binding(email, SubscriptionChannel.SLACK).status)
            assertNull(binding(email, SubscriptionChannel.SLACK).address)
            assertEquals(ChannelBindingStatus.REVOKED, binding(email, SubscriptionChannel.DISCORD).status)
            assertEquals(ChannelBindingStatus.ACTIVE, binding(email, SubscriptionChannel.TELEGRAM).status)
        }
        assertTrue(subscriptions(SUBSCRIBER_EMAIL).all { it.enabled && it.channels == setOf(SubscriptionChannel.TELEGRAM) })
        assertTrue(subscriptions(ADMIN_EMAIL).isEmpty())
    }

    @Test
    @DisplayName("주소를 모두 비우고 다시 실행하면 두 사용자의 바인딩을 해지하고 구독자의 구독을 비활성화하며, 주소를 다시 넣으면 되살린다")
    fun disableAndRestoreOnRerun() {
        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()

        runSeed(UserSeedProperties(), UserTestFixture.CLOCK)
        flushAndClear()

        assertTrue(SubscriptionChannel.entries.all { binding(SUBSCRIBER_EMAIL, it).status == ChannelBindingStatus.REVOKED })
        assertTrue(SubscriptionChannel.entries.all { binding(ADMIN_EMAIL, it).status == ChannelBindingStatus.REVOKED })
        assertTrue(subscriptions(SUBSCRIBER_EMAIL).none { it.enabled })
        assertTrue(keywordJpaRepository.findAllWithEnabledSubscription().isEmpty())

        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()

        assertTrue(SubscriptionChannel.entries.all { binding(SUBSCRIBER_EMAIL, it).status == ChannelBindingStatus.ACTIVE })
        assertTrue(SubscriptionChannel.entries.all { binding(ADMIN_EMAIL, it).status == ChannelBindingStatus.ACTIVE })
        assertTrue(subscriptions(SUBSCRIBER_EMAIL).all { it.enabled && it.channels == SubscriptionChannel.entries.toSet() })
        assertTrue(subscriptions(ADMIN_EMAIL).isEmpty())
    }

    @Test
    @DisplayName("이미 있는 바인딩의 주소가 설정값과 다르면 사용자마다 자기 설정값으로 바꾼다")
    fun rebindWhenConfiguredAddressDiffers() {
        runSeed(
            properties(
                subscriber = SeedChannelAddressProperties(slack = PREVIOUS_SUBSCRIBER_SLACK),
                admin = SeedChannelAddressProperties(slack = PREVIOUS_ADMIN_SLACK)
            ),
            UserTestFixture.CLOCK
        )
        flushAndClear()
        val later = UserTestFixture.clockAfter(Duration.ofHours(1))

        runSeed(configured(), later)
        flushAndClear()

        val subscriberBinding = binding(SUBSCRIBER_EMAIL, SubscriptionChannel.SLACK)
        val adminBinding = binding(ADMIN_EMAIL, SubscriptionChannel.SLACK)
        assertEquals(SUBSCRIBER_SLACK, subscriberBinding.address?.value)
        assertEquals(ADMIN_SLACK, adminBinding.address?.value)
        assertEquals(later.instant(), subscriberBinding.boundAt)
        assertEquals(later.instant(), adminBinding.boundAt)
        listOf(SUBSCRIBER_EMAIL, ADMIN_EMAIL).forEach { email ->
            assertEquals(1, channelBindingJpaRepository.findAllByUserId(userId(email)).count { it.channel == SubscriptionChannel.SLACK })
        }
    }

    @Test
    @DisplayName("주소가 같으면 다시 저장하지 않아 두 사용자의 boundAt이 그대로다")
    fun keepBindingWhenAddressIsSame() {
        runSeed(configured(), UserTestFixture.CLOCK)
        flushAndClear()
        val later = UserTestFixture.clockAfter(Duration.ofHours(1))

        runSeed(configured(), later)
        flushAndClear()

        assertEquals(UserTestFixture.NOW, binding(SUBSCRIBER_EMAIL, SubscriptionChannel.SLACK).boundAt)
        assertEquals(UserTestFixture.NOW, binding(ADMIN_EMAIL, SubscriptionChannel.SLACK).boundAt)
    }

    @Test
    @DisplayName("구독자나 관리자의 주소 형식이 채널과 맞지 않으면 아무것도 심지 않고 시드가 실패한다")
    fun failOnInvalidConfiguredAddress() {
        val invalidSlack = SeedChannelAddressProperties(slack = "https://example.com/not-slack")

        assertFailsWith<IllegalArgumentException> {
            runSeed(properties(subscriber = invalidSlack, admin = adminAddresses()), UserTestFixture.CLOCK)
        }
        assertFailsWith<IllegalArgumentException> {
            runSeed(properties(subscriber = subscriberAddresses(), admin = invalidSlack), UserTestFixture.CLOCK)
        }
        assertNull(userJpaRepository.findByEmail(SUBSCRIBER_EMAIL))
        assertTrue(channelBindingJpaRepository.findAll().isEmpty())
        assertTrue(keywordJpaRepository.findAll().isEmpty())
    }

    private fun runSeed(properties: UserSeedProperties, clock: Clock) {
        LocalSeedDataConfig().localSeedDataInitializer(
            userJpaRepository = userJpaRepository,
            channelBindingJpaRepository = channelBindingJpaRepository,
            keywordJpaRepository = keywordJpaRepository,
            subscriptionJpaRepository = subscriptionJpaRepository,
            addressCipherPort = addressCipherPort,
            clock = clock,
            seedProperties = properties
        ).run(DefaultApplicationArguments())
    }

    private fun userId(email: String): UUID {
        return assertNotNull(userJpaRepository.findByEmail(email)).id
    }

    private fun binding(email: String, channel: SubscriptionChannel): ChannelBinding {
        val entity = assertNotNull(channelBindingJpaRepository.findByUserIdAndChannel(userId(email), channel))
        return entity.toDomain(addressCipherPort)
    }

    private fun subscriptions(email: String): List<Subscription> {
        return subscriptionJpaRepository.findAllByUserId(userId(email)).map { it.toDomain() }
    }

    private fun configured(): UserSeedProperties {
        return properties(subscriber = subscriberAddresses(), admin = adminAddresses())
    }

    private fun telegramOnly(): UserSeedProperties {
        return properties(
            subscriber = SeedChannelAddressProperties(telegram = SUBSCRIBER_TELEGRAM),
            admin = SeedChannelAddressProperties(telegram = ADMIN_TELEGRAM)
        )
    }

    private fun properties(
        subscriber: SeedChannelAddressProperties = SeedChannelAddressProperties(),
        admin: SeedChannelAddressProperties = SeedChannelAddressProperties()
    ): UserSeedProperties {
        return UserSeedProperties(subscriberAddresses = subscriber, adminAddresses = admin)
    }

    private fun subscriberAddresses(): SeedChannelAddressProperties {
        return SeedChannelAddressProperties(slack = SUBSCRIBER_SLACK, discord = SUBSCRIBER_DISCORD, telegram = SUBSCRIBER_TELEGRAM)
    }

    private fun adminAddresses(): SeedChannelAddressProperties {
        return SeedChannelAddressProperties(slack = ADMIN_SLACK, discord = ADMIN_DISCORD, telegram = ADMIN_TELEGRAM)
    }

    private companion object {
        val SEED_KEYWORDS = listOf("TRUMP", "NVIDIA", "SPACE-X", "TESLA", "이란")
        const val SUBSCRIBER_EMAIL = "subscriber@kachi.local"
        const val ADMIN_EMAIL = "admin@kachi.local"
        const val PREVIOUS_SUBSCRIBER_SLACK = "https://hooks.slack.com/services/LOCAL/SEED/subscriber-previous"
        const val PREVIOUS_ADMIN_SLACK = "https://hooks.slack.com/services/LOCAL/SEED/admin-previous"
        const val SUBSCRIBER_SLACK = "https://hooks.slack.com/services/T111/B222/subscriber"
        const val SUBSCRIBER_DISCORD = "https://discord.com/api/webhooks/111111/subscriber"
        const val SUBSCRIBER_TELEGRAM = "987654321"
        const val ADMIN_SLACK = "https://hooks.slack.com/services/T333/B444/admin"
        const val ADMIN_DISCORD = "https://discord.com/api/webhooks/333333/admin"
        const val ADMIN_TELEGRAM = "123456789"
    }
}
