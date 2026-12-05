package me.rgunny.kachi.user.config

import java.time.Clock
import java.time.Instant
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
import me.rgunny.kachi.user.domain.UserRole
import me.rgunny.kachi.user.domain.UserStatus
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile

/**
 * 로컬 개발용 시드 데이터.
 *
 * `local` 프로파일에서만 기동 시 한 번 실행되어 시드 키워드와 관리자 사용자를 심는다.
 * 관리자의 바인딩은 [UserSeedProperties]에 주소가 설정된 채널에만 심고, 관리자는 그 채널들로 시드 키워드를 구독한다.
 * 주소가 설정된 채널이 없으면 바인딩과 구독을 심지 않고, 활성 키워드 API는 비어 있다.
 * 재기동하면 관리자의 바인딩과 구독을 설정에 다시 맞춘다.
 * 주소가 바뀐 채널은 새 주소로 바꾸고, 주소를 비운 채널은 바인딩을 해지하고 구독 채널에서 빼며, 설정된 채널이 없어지면 구독을 비활성화한다.
 * 키워드와 관리자 사용자는 find-or-create라 재기동해도 중복이 생기지 않는다.
 *
 * 유스케이스가 아니라 JPA repository를 직접 쓴다. 유스케이스를 거치면 활성 사용자·채널 바인딩 검증을 시드가 만족시켜야 하고,
 * repository를 직접 만지는 코드는 레이어 규칙상 config에만 둘 수 있다.
 */
@Configuration
@Profile("local")
@EnableConfigurationProperties(UserSeedProperties::class)
class LocalSeedDataConfig {

    /** canonical 키워드 -> 관리자 사용자 -> 주소가 설정된 채널의 바인딩 -> 나머지 채널의 바인딩 해지 -> 구독 순으로 맞추고 결과를 한 줄 남긴다. */
    @Bean
    fun localSeedDataInitializer(
        userJpaRepository: UserJpaRepository,
        channelBindingJpaRepository: ChannelBindingJpaRepository,
        keywordJpaRepository: KeywordJpaRepository,
        subscriptionJpaRepository: SubscriptionJpaRepository,
        addressCipherPort: AddressCipherPort,
        clock: Clock,
        seedProperties: UserSeedProperties
    ): ApplicationRunner {
        return ApplicationRunner {
            val now = Instant.now(clock)
            val keywords = SEED_KEYWORD_NAMES.map { findOrCreateKeyword(keywordJpaRepository, it, now) }
            val adminUser = findOrCreateAdminUser(userJpaRepository, now)
            val adminAddresses = configuredAdminAddresses(seedProperties)
            adminAddresses.forEach { address ->
                findOrCreateBinding(channelBindingJpaRepository, addressCipherPort, adminUser, address, now)
            }
            val adminChannels = adminAddresses.map { it.channel }.toSet()
            SubscriptionChannel.entries.filterNot { it in adminChannels }.forEach { channel ->
                revokeBinding(channelBindingJpaRepository, addressCipherPort, adminUser, channel, now)
            }
            val adminSubscriptions = keywords.mapNotNull {
                syncSubscription(subscriptionJpaRepository, adminUser, it, adminChannels, now)
            }

            if (adminChannels.isEmpty()) {
                log.warn("Local seed created no binding and no subscription because no admin address is configured")
            }
            log.info(
                "Local seed data initialized keywords={} adminUserId={} adminChannels={} adminSubscriptionCount={}",
                keywords.map { it.canonicalKey.value },
                adminUser.id,
                adminChannels,
                adminSubscriptions.size
            )
        }
    }

    /**
     * 관리자 사용자를 이메일로 찾고 없으면 ADMIN 역할로 만든다.
     * 가입 경로는 역할을 USER로 고정하므로 `restore`로 직접 조립한다.
     */
    private fun findOrCreateAdminUser(userJpaRepository: UserJpaRepository, registeredAt: Instant): User {
        val existingUser = userJpaRepository.findByEmail(SEED_ADMIN_EMAIL)
        if (existingUser != null) {
            return existingUser.toDomain()
        }

        val adminUser = User.restore(
            id = UserId.newId(),
            email = Email.of(SEED_ADMIN_EMAIL),
            nickname = Nickname.of(SEED_ADMIN_NICKNAME),
            status = UserStatus.ACTIVE,
            role = UserRole.ADMIN,
            authProvider = AuthProvider.LOCAL,
            providerUserId = null,
            registeredAt = registeredAt,
            lastLoginAt = null,
            deactivatedAt = null
        )

        return userJpaRepository.save(UserJpaEntity.from(adminUser)).toDomain()
    }

    /**
     * 주소가 설정된 채널의 관리자 주소를 돌려준다.
     *
     * 형식이 틀린 주소가 있으면 [IllegalArgumentException]을 던진다.
     */
    private fun configuredAdminAddresses(seedProperties: UserSeedProperties): List<ChannelAddress> {
        return SubscriptionChannel.entries.mapNotNull { channel ->
            seedProperties.adminAddresses.of(channel)?.let { ChannelAddress.of(channel, it) }
        }
    }

    /**
     * 사용자의 채널 바인딩을 찾고, 없으면 만들고, 해지돼 있거나 주소가 다르면 이 주소로 ACTIVE가 되게 한다.
     * 활성이고 주소도 같으면 저장하지 않는다.
     */
    private fun findOrCreateBinding(
        channelBindingJpaRepository: ChannelBindingJpaRepository,
        addressCipherPort: AddressCipherPort,
        user: User,
        address: ChannelAddress,
        createdAt: Instant
    ): ChannelBinding {
        val existing = channelBindingJpaRepository.findByUserIdAndChannel(user.id.value, address.channel)
        if (existing != null) {
            val binding = existing.toDomain(addressCipherPort)
            return if (binding.isActive && binding.address == address) {
                binding
            } else {
                channelBindingJpaRepository.save(ChannelBindingJpaEntity.from(binding.bindAddress(address, createdAt), addressCipherPort))
                    .toDomain(addressCipherPort)
            }
        }

        val binding = ChannelBinding.createWithAddress(userId = user.id, address = address, createdAt = createdAt)

        return channelBindingJpaRepository.save(ChannelBindingJpaEntity.from(binding, addressCipherPort)).toDomain(addressCipherPort)
    }

    /** 사용자의 채널 바인딩이 있고 해지되지 않았으면 해지한다. */
    private fun revokeBinding(
        channelBindingJpaRepository: ChannelBindingJpaRepository,
        addressCipherPort: AddressCipherPort,
        user: User,
        channel: SubscriptionChannel,
        revokedAt: Instant
    ) {
        val binding = channelBindingJpaRepository.findByUserIdAndChannel(user.id.value, channel)
            ?.toDomain(addressCipherPort)
            ?: return
        if (binding.status == ChannelBindingStatus.REVOKED) {
            return
        }

        channelBindingJpaRepository.save(ChannelBindingJpaEntity.from(binding.revoke(revokedAt), addressCipherPort))
    }

    /** 이름을 정규화해 canonical 키워드를 찾고 없으면 원문을 displayName으로 만든다. */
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

    /**
     * 사용자의 구독을 [channels]에 맞춘다.
     *
     * [channels]가 비어 있으면 있는 구독을 비활성화하고 null을 돌려준다.
     * 그렇지 않으면 없는 구독은 만들고, 있는 구독은 채널이 다르거나 비활성화돼 있을 때만 고쳐 저장한다.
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

    companion object {
        private val log = LoggerFactory.getLogger(LocalSeedDataConfig::class.java)

        private val SEED_KEYWORD_NAMES = listOf("TRUMP", "NVIDIA", "SPACE-X", "TESLA", "이란")
        private const val SEED_ADMIN_EMAIL = "admin@kachi.local"
        private const val SEED_ADMIN_NICKNAME = "admin"
    }
}
