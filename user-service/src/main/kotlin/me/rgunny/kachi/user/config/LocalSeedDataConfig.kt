package me.rgunny.kachi.user.config

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.user.adapter.outbound.persistence.auth.AdminJpaRepository
import me.rgunny.kachi.user.adapter.outbound.persistence.binding.ChannelBindingJpaEntity
import me.rgunny.kachi.user.adapter.outbound.persistence.binding.ChannelBindingJpaRepository
import me.rgunny.kachi.user.adapter.outbound.persistence.keyword.KeywordJpaEntity
import me.rgunny.kachi.user.adapter.outbound.persistence.keyword.KeywordJpaRepository
import me.rgunny.kachi.user.adapter.outbound.persistence.subscription.SubscriptionJpaEntity
import me.rgunny.kachi.user.adapter.outbound.persistence.subscription.SubscriptionJpaRepository
import me.rgunny.kachi.user.adapter.outbound.persistence.user.UserJpaEntity
import me.rgunny.kachi.user.adapter.outbound.persistence.user.UserJpaRepository
import me.rgunny.kachi.user.application.port.outbound.binding.AddressCipherPort
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.CanonicalKey
import me.rgunny.kachi.user.domain.ChannelAddress
import me.rgunny.kachi.user.domain.ChannelBinding
import me.rgunny.kachi.user.domain.ChannelBindingStatus
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Keyword
import me.rgunny.kachi.user.domain.KeywordName
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.Subscription
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile

/**
 * 로컬 개발용 시드 키워드와 구독자를 심고 구독자와 관리자의 채널 바인딩을 설정에 맞추는 구성.
 */
@Configuration
@Profile("local")
@EnableConfigurationProperties(UserSeedProperties::class)
class LocalSeedDataConfig {

    /** 시드 키워드, 구독자의 바인딩과 구독, 관리자의 바인딩을 차례로 맞추는 runner를 만드는 함수. */
    @Bean
    fun localSeedDataInitializer(
        userJpaRepository: UserJpaRepository,
        adminJpaRepository: AdminJpaRepository,
        channelBindingJpaRepository: ChannelBindingJpaRepository,
        keywordJpaRepository: KeywordJpaRepository,
        subscriptionJpaRepository: SubscriptionJpaRepository,
        addressCipherPort: AddressCipherPort,
        clock: Clock,
        seedProperties: UserSeedProperties
    ): ApplicationRunner {
        return ApplicationRunner {
            val now = Instant.now(clock)
            val subscriberAddresses = configuredAddresses(seedProperties.subscriberAddresses)
            val adminAddresses = configuredAddresses(seedProperties.adminAddresses)
            val keywords = SEED_KEYWORD_NAMES.map { findOrCreateKeyword(keywordJpaRepository, it, now) }

            val subscriber = findOrCreateUser(userJpaRepository, SEED_SUBSCRIBER_EMAIL) { newSubscriber(now) }
            val subscriberChannels = syncBindings(channelBindingJpaRepository, addressCipherPort, subscriber.id, subscriberAddresses, now)
            val subscriberSubscriptions = keywords.mapNotNull {
                syncSubscription(subscriptionJpaRepository, subscriber, it, subscriberChannels, now)
            }

            val adminId = UserId.of(checkNotNull(adminJpaRepository.findAdminId()) { "관리자를 시드보다 먼저 맞춰야 합니다" })
            val adminChannels = syncBindings(channelBindingJpaRepository, addressCipherPort, adminId, adminAddresses, now)

            if (subscriberChannels.isEmpty()) {
                log.warn("Local seed subscriber has no configured address, so no keyword is active and news collection does not run")
            }
            if (adminChannels.isEmpty()) {
                log.warn("Admin has no configured address, so admin notifications are not sent")
            }
            log.info(
                "Local seed data initialized keywords={} subscriberUserId={} subscriberChannels={} subscriberSubscriptionCount={} adminUserId={} adminChannels={}",
                keywords.map { it.canonicalKey.value },
                subscriber.id,
                subscriberChannels,
                subscriberSubscriptions.size,
                adminId,
                adminChannels
            )
        }
    }

    private fun findOrCreateKeyword(
        keywordJpaRepository: KeywordJpaRepository,
        name: String,
        createdAt: Instant
    ): Keyword {
        val canonicalKey = CanonicalKey.of(name)
        val existing = keywordJpaRepository.findByCanonicalKey(canonicalKey.value)
        if (existing != null) {
            return existing.toDomain()
        }

        val keyword = Keyword.create(displayName = KeywordName.of(name), createdAt = createdAt)

        return keywordJpaRepository.save(KeywordJpaEntity.from(keyword)).toDomain()
    }

    private fun findOrCreateUser(userJpaRepository: UserJpaRepository, email: String, newUser: () -> User): User {
        val existingUser = userJpaRepository.findByEmail(email)
        if (existingUser != null) {
            return existingUser.toDomain()
        }

        return userJpaRepository.save(UserJpaEntity.from(newUser())).toDomain()
    }

    /**
     * 사용자의 채널 바인딩을 [addresses]에 맞추고 주소가 설정된 채널을 돌려주는 함수(나머지 채널의 바인딩은 해지).
     */
    private fun syncBindings(
        channelBindingJpaRepository: ChannelBindingJpaRepository,
        addressCipherPort: AddressCipherPort,
        userId: UserId,
        addresses: List<ChannelAddress>,
        now: Instant
    ): Set<SubscriptionChannel> {
        addresses.forEach { address ->
            findOrCreateBinding(channelBindingJpaRepository, addressCipherPort, userId, address, now)
        }
        val channels = addresses.map { it.channel }.toSet()
        SubscriptionChannel.entries.filterNot { it in channels }.forEach { channel ->
            revokeBinding(channelBindingJpaRepository, addressCipherPort, userId, channel, now)
        }

        return channels
    }

    /**
     * 사용자의 채널 바인딩을 찾거나 만들어 이 주소로 ACTIVE가 되게 하는 함수.
     */
    private fun findOrCreateBinding(
        channelBindingJpaRepository: ChannelBindingJpaRepository,
        addressCipherPort: AddressCipherPort,
        userId: UserId,
        address: ChannelAddress,
        createdAt: Instant
    ): ChannelBinding {
        val existing = channelBindingJpaRepository.findByUserIdAndChannel(userId.value, address.channel)
        if (existing != null) {
            val binding = existing.toDomain(addressCipherPort)
            return if (binding.isActive && binding.address == address) {
                binding
            } else {
                channelBindingJpaRepository.save(ChannelBindingJpaEntity.from(binding.bindAddress(address, createdAt), addressCipherPort))
                    .toDomain(addressCipherPort)
            }
        }

        val binding = ChannelBinding.createWithAddress(userId = userId, address = address, createdAt = createdAt)

        return channelBindingJpaRepository.save(ChannelBindingJpaEntity.from(binding, addressCipherPort)).toDomain(addressCipherPort)
    }

    private fun revokeBinding(
        channelBindingJpaRepository: ChannelBindingJpaRepository,
        addressCipherPort: AddressCipherPort,
        userId: UserId,
        channel: SubscriptionChannel,
        revokedAt: Instant
    ) {
        val binding = channelBindingJpaRepository.findByUserIdAndChannel(userId.value, channel)
            ?.toDomain(addressCipherPort)
            ?: return
        if (binding.status == ChannelBindingStatus.REVOKED) {
            return
        }

        channelBindingJpaRepository.save(ChannelBindingJpaEntity.from(binding.revoke(revokedAt), addressCipherPort))
    }

    /**
     * 사용자의 구독을 [channels]에 맞추는 함수([channels]가 비어 있으면 있는 구독을 비활성화하고 null).
     */
    private fun syncSubscription(
        subscriptionJpaRepository: SubscriptionJpaRepository,
        user: User,
        keyword: Keyword,
        channels: Set<SubscriptionChannel>,
        now: Instant
    ): Subscription? {
        val existing = subscriptionJpaRepository.findByUserIdAndKeywordId(user.id.value, keyword.id.value)?.toDomain()
        if (channels.isEmpty()) {
            if (existing != null && existing.enabled) {
                subscriptionJpaRepository.save(SubscriptionJpaEntity.from(existing.disable(now)))
            }
            return null
        }
        if (existing == null) {
            val subscription = Subscription.create(
                userId = user.id,
                keywordId = keyword.id,
                channels = channels,
                registeredAt = now
            )
            return subscriptionJpaRepository.save(SubscriptionJpaEntity.from(subscription)).toDomain()
        }
        if (existing.enabled && existing.channels == channels) {
            return existing
        }

        val synced = existing.changeChannels(channels).enable()

        return subscriptionJpaRepository.save(SubscriptionJpaEntity.from(synced)).toDomain()
    }

    /**
     * 주소가 설정된 채널의 주소를 읽는 함수(형식이 틀린 주소가 있으면 [IllegalArgumentException]을 던짐).
     */
    private fun configuredAddresses(addresses: SeedChannelAddressProperties): List<ChannelAddress> {
        return SubscriptionChannel.entries.mapNotNull { channel ->
            addresses.of(channel)?.let { ChannelAddress.of(channel, it) }
        }
    }

    private fun newSubscriber(registeredAt: Instant): User {
        return User.register(
            email = Email.of(SEED_SUBSCRIBER_EMAIL),
            nickname = Nickname.of(SEED_SUBSCRIBER_NICKNAME),
            authProvider = AuthProvider.LOCAL,
            providerUserId = null,
            registeredAt = registeredAt
        )
    }

    companion object {
        private val log = LoggerFactory.getLogger(LocalSeedDataConfig::class.java)

        private val SEED_KEYWORD_NAMES = listOf("TRUMP", "NVIDIA", "SPACE-X", "TESLA", "이란", "쿠바", "호르무즈", "브렌트유", "국제유가")
        private const val SEED_SUBSCRIBER_EMAIL = "subscriber@kachi.local"
        private const val SEED_SUBSCRIBER_NICKNAME = "subscriber"
    }
}
