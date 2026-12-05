package me.rgunny.kachi.user.config

import me.rgunny.kachi.user.domain.SubscriptionChannel

/**
 * 시드 사용자 한 명에게 심을 채널별 수신 주소.
 *
 * 비어 있는 채널에는 바인딩을 심지 않는다.
 */
data class SeedChannelAddressProperties(
    val slack: String = "",
    val discord: String = "",
    val telegram: String = ""
) {

    /**
     * [channel]에 설정된 주소.
     *
     * 앞뒤 공백을 잘라 돌려주고, 공백뿐이면 null이다.
     */
    fun of(channel: SubscriptionChannel): String? {
        val value = when (channel) {
            SubscriptionChannel.SLACK -> slack
            SubscriptionChannel.DISCORD -> discord
            SubscriptionChannel.TELEGRAM -> telegram
        }
        return value.trim().ifEmpty { null }
    }
}
