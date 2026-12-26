package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.exception.DuplicateEmailException
import me.rgunny.kachi.user.application.port.inbound.user.model.DeactivateUserCommand
import me.rgunny.kachi.user.application.port.inbound.user.DeactivateUserUseCase
import me.rgunny.kachi.user.application.port.inbound.user.model.RegisterUserCommand
import me.rgunny.kachi.user.application.port.inbound.user.model.RegisterUserResult
import me.rgunny.kachi.user.application.port.inbound.user.RegisterUserUseCase
import me.rgunny.kachi.user.application.port.outbound.binding.ChannelBindingPersistencePort
import me.rgunny.kachi.user.application.port.outbound.subscription.SubscriptionPersistencePort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.User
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
) : RegisterUserUseCase, DeactivateUserUseCase {

    override fun register(command: RegisterUserCommand): RegisterUserResult {
        val email = Email.of(command.email)
        val nickname = Nickname.of(command.nickname)
        val providerUserId = command.providerUserId?.let(ProviderUserId::of)

        if (userPersistencePort.existsByEmail(email)) {
            throw DuplicateEmailException(email)
        }

        val user = User.register(
            email = email,
            nickname = nickname,
            authProvider = command.authProvider,
            providerUserId = providerUserId,
            registeredAt = Instant.now(clock)
        )

        return RegisterUserResult.from(userPersistencePort.save(user))
    }

    @Transactional
    override fun deactivate(command: DeactivateUserCommand) {
        // 1. 탈퇴 대상 사용자가 현재 활성 상태인지 확인하고, 같은 사용자의 등록과 로그인을 기다리게 한다.
        val user = activeUserValidator.getForUpdate(command.userId)

        // 2. 알림이 더 나가지 않게 구독과 수신 주소를 지운다.
        subscriptionPersistencePort.deleteAllByUserId(user.id)
        channelBindingPersistencePort.deleteAllByUserId(user.id)

        // 3. 사용자 상태를 DELETED로 변경하고 탈퇴 시각을 기록한다.
        userPersistencePort.save(user.deactivate(Instant.now(clock)))
    }
}
