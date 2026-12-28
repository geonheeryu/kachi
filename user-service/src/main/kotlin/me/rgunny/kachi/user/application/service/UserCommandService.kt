package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.port.inbound.user.model.DeactivateUserCommand
import me.rgunny.kachi.user.application.port.inbound.user.DeactivateUserUseCase
import me.rgunny.kachi.user.application.port.outbound.binding.ChannelBindingPersistencePort
import me.rgunny.kachi.user.application.port.outbound.subscription.SubscriptionPersistencePort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

@Service
class UserCommandService(
    private val userPersistencePort: UserPersistencePort,
    private val subscriptionPersistencePort: SubscriptionPersistencePort,
    private val channelBindingPersistencePort: ChannelBindingPersistencePort,
    private val clock: Clock,
    private val activeUserValidator: ActiveUserValidator
) : DeactivateUserUseCase {

    @Transactional
    override fun deactivate(command: DeactivateUserCommand) {
        // 1. 탈퇴 대상 사용자가 현재 활성 상태인지 확인하고, 같은 사용자의 등록과 로그인을 기다리게 한다.
        val user = activeUserValidator.getForUpdate(command.userId)

        // 2. 구독과 채널 바인딩을 지운다.
        subscriptionPersistencePort.deleteAllByUserId(user.id)
        channelBindingPersistencePort.deleteAllByUserId(user.id)

        // 3. 사용자 상태를 DELETED로 변경하고 탈퇴 시각을 기록한다.
        userPersistencePort.save(user.deactivate(Instant.now(clock)))
    }
}
