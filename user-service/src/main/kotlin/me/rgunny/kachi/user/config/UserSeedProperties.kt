package me.rgunny.kachi.user.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 로컬 시드 설정.
 *
 * [subscriberAddresses]는 시드 구독자, [adminAddresses]는 시드 관리자의 채널별 수신 주소다.
 */
@ConfigurationProperties(prefix = "kachi.user.seed")
data class UserSeedProperties(
    val subscriberAddresses: SeedChannelAddressProperties = SeedChannelAddressProperties(),
    val adminAddresses: SeedChannelAddressProperties = SeedChannelAddressProperties()
)
