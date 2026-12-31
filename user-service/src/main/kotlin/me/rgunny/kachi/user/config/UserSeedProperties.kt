package me.rgunny.kachi.user.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 시드 구독자와 관리자의 채널별 수신 주소를 담는 로컬 시드 설정.
 */
@ConfigurationProperties(prefix = "kachi.user.seed")
data class UserSeedProperties(
    val subscriberAddresses: SeedChannelAddressProperties = SeedChannelAddressProperties(),
    val adminAddresses: SeedChannelAddressProperties = SeedChannelAddressProperties()
)
