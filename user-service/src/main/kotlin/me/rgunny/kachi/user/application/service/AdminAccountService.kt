package me.rgunny.kachi.user.application.service

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.user.application.exception.AdminEmailInUseException
import me.rgunny.kachi.user.application.port.inbound.admin.SyncAdminAccountUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand
import me.rgunny.kachi.user.application.port.outbound.auth.AdminCredentialPersistencePort
import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.application.port.outbound.binding.ChannelBindingPersistencePort
import me.rgunny.kachi.user.application.port.outbound.subscription.SubscriptionPersistencePort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.application.port.outbound.withdrawal.WithdrawnUserPersistencePort
import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserRole
import me.rgunny.kachi.user.domain.WithdrawnUser
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 설정에 적힌 관리자 하나만 남기는 서비스.
 */
@Service
class AdminAccountService(
    private val userPersistencePort: UserPersistencePort,
    private val adminCredentialPersistencePort: AdminCredentialPersistencePort,
    private val subscriptionPersistencePort: SubscriptionPersistencePort,
    private val channelBindingPersistencePort: ChannelBindingPersistencePort,
    private val withdrawnUserPersistencePort: WithdrawnUserPersistencePort,
    private val passwordHashPort: PasswordHashPort,
    private val clock: Clock
) : SyncAdminAccountUseCase {

    @Transactional
    override fun sync(command: SyncAdminAccountCommand) {
        // 1. 설정의 이메일을 쓰는 사용자를 찾아 lock을 잡는다.
        val user = userPersistencePort.findByEmail(command.email)?.let { userPersistencePort.findByIdForUpdate(it.id) }

        // 2. 없으면 관리자를 만들고, 있으면 비밀번호를 설정에 맞춘다.
        val adminId = if (user == null) register(command) else update(user, command.password)

        // 3. 설정에 없는 관리자를 지운다.
        userPersistencePort.findAllByRole(UserRole.ADMIN)
            .filter { it.id != adminId }
            .forEach { delete(it.id) }
    }

    private fun register(command: SyncAdminAccountCommand): UserId {
        val admin = userPersistencePort.save(User.registerAdmin(command.email, Nickname.of(ADMIN_NICKNAME), Instant.now(clock)))
        // 없는 로그인 정보를 lock으로 조회하면 함께 뜬 인스턴스끼리 gap lock으로 deadlock
        adminCredentialPersistencePort.save(AdminCredential.create(admin.id, passwordHashPort.hash(command.password)))

        return admin.id
    }

    private fun update(user: User, password: AdminPassword): UserId {
        if (user.role != UserRole.ADMIN) {
            throw AdminEmailInUseException()
        }

        val credential = adminCredentialPersistencePort.findByUserIdForUpdate(user.id)
        if (credential == null) {
            adminCredentialPersistencePort.save(AdminCredential.create(user.id, passwordHashPort.hash(password)))
        } else if (!passwordHashPort.matches(password, credential.passwordHash)) {
            adminCredentialPersistencePort.save(credential.changePassword(passwordHashPort.hash(password)))
        }

        return user.id
    }

    private fun delete(userId: UserId) {
        adminCredentialPersistencePort.deleteByUserId(userId)
        subscriptionPersistencePort.deleteAllByUserId(userId)
        channelBindingPersistencePort.deleteAllByUserId(userId)
        userPersistencePort.deleteById(userId)
        withdrawnUserPersistencePort.save(WithdrawnUser.create(userId, Instant.now(clock)))
        log.info("Deleted admin account missing from settings userId={}", userId)
    }

    companion object {
        private val log = LoggerFactory.getLogger(AdminAccountService::class.java)

        private const val ADMIN_NICKNAME = "admin"
    }
}
