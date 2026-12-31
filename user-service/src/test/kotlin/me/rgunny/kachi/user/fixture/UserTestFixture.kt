package me.rgunny.kachi.user.fixture

import me.rgunny.kachi.user.config.SeedChannelAddressProperties
import me.rgunny.kachi.user.config.UserSeedProperties
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.ChannelAddress
import me.rgunny.kachi.user.domain.ChannelBinding
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Keyword
import me.rgunny.kachi.user.domain.KeywordId
import me.rgunny.kachi.user.domain.KeywordName
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.Subscription
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserStatus
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * user-service 테스트가 공유하는 고정 시간과 도메인 객체의 팩토리.
 */
object UserTestFixture {
    val NOW: Instant = Instant.parse("2026-05-20T00:00:00Z")
    val CLOCK: Clock = Clock.fixed(NOW, ZoneOffset.UTC)

    /** [NOW]에서 [offset]만큼 지난 시각에 고정한 Clock을 만드는 함수. */
    fun clockAfter(offset: Duration): Clock {
        return Clock.fixed(NOW.plus(offset), ZoneOffset.UTC)
    }

    /** 이메일, 닉네임, provider를 고정값으로 채운 사용자를 만드는 함수. */
    fun user(id: UserId = UserId.newId(), status: UserStatus = UserStatus.ACTIVE): User {
        return User.restore(
            id = id,
            email = Email.of("rgunny@kachi.com"),
            nickname = Nickname.of("rgunny"),
            status = status,
            authProvider = AuthProvider.GOOGLE,
            providerUserId = ProviderUserId.of("google-123"),
            registeredAt = NOW,
            lastLoginAt = null,
            deactivatedAt = null
        )
    }

    /** 원문 [name]으로 canonical 키워드를 만드는 함수. */
    fun keyword(name: String, createdAt: Instant = NOW): Keyword {
        return Keyword.create(displayName = KeywordName.of(name), createdAt = createdAt)
    }

    /** 채널의 형식에 맞는 주소를 만드는 함수. */
    fun address(channel: SubscriptionChannel): ChannelAddress {
        val value = when (channel) {
            SubscriptionChannel.SLACK -> "https://hooks.slack.com/services/T000/B000/XXXX"
            SubscriptionChannel.DISCORD -> "https://discord.com/api/webhooks/1234/abcd"
            SubscriptionChannel.TELEGRAM -> "123456789"
        }

        return ChannelAddress.of(channel, value)
    }

    /** 주소가 있는 ACTIVE 바인딩을 만드는 함수. */
    fun activeBinding(userId: UserId, channel: SubscriptionChannel, boundAt: Instant = NOW): ChannelBinding {
        return ChannelBinding.createWithAddress(userId = userId, address = address(channel), createdAt = boundAt)
    }

    /** 구독자와 관리자의 모든 채널에 [address]를 넣은 시드 설정을 만드는 함수. */
    fun seedProperties(address: String): UserSeedProperties {
        val addresses = SeedChannelAddressProperties(slack = address, discord = address, telegram = address)

        return UserSeedProperties(subscriberAddresses = addresses, adminAddresses = addresses)
    }

    /** 활성 구독을 만드는 함수. */
    fun subscription(
        userId: UserId,
        keywordId: KeywordId,
        channels: Set<SubscriptionChannel> = setOf(SubscriptionChannel.SLACK),
        registeredAt: Instant = NOW
    ): Subscription {
        return Subscription.create(
            userId = userId,
            keywordId = keywordId,
            channels = channels,
            registeredAt = registeredAt
        )
    }
}
