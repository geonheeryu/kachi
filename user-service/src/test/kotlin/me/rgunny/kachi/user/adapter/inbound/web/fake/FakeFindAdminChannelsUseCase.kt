package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.internal.FindAdminChannelsUseCase
import me.rgunny.kachi.user.application.port.inbound.internal.model.UserChannelsResult
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.UserId

/**
 * SLACK과 TELEGRAM 채널을 가진 관리자를 돌려주는 유스케이스 대역.
 */
class FakeFindAdminChannelsUseCase : FindAdminChannelsUseCase {

    var result: UserChannelsResult? = UserChannelsResult(
        userId = UserId.newId(),
        channels = setOf(SubscriptionChannel.TELEGRAM, SubscriptionChannel.SLACK)
    )

    override fun findAdminChannels(): UserChannelsResult? = result
}
