package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.port.inbound.internal.FindAdminChannelsUseCase
import me.rgunny.kachi.user.application.port.inbound.internal.model.UserChannelsResult
import me.rgunny.kachi.user.application.port.outbound.auth.AdminPersistencePort
import me.rgunny.kachi.user.application.port.outbound.binding.ChannelBindingPersistencePort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 관리자가 알림을 받을 채널을 조회하는 서비스.
 */
@Service
@Transactional(readOnly = true)
class AdminChannelsQueryService(
    private val adminPersistencePort: AdminPersistencePort,
    private val channelBindingPersistencePort: ChannelBindingPersistencePort
) : FindAdminChannelsUseCase {

    override fun findAdminChannels(): UserChannelsResult? {
        val adminId = adminPersistencePort.findId() ?: return null
        val channels = channelBindingPersistencePort.findAllByUserId(adminId)
            .filter { it.isActive }
            .map { it.channel }
            .toSet()

        return if (channels.isEmpty()) null else UserChannelsResult(userId = adminId, channels = channels)
    }
}
