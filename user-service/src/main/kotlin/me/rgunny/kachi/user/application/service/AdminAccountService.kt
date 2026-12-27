package me.rgunny.kachi.user.application.service

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.user.application.exception.AdminEmailInUseException
import me.rgunny.kachi.user.application.port.inbound.auth.SyncAdminAccountUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.SyncAdminAccountCommand
import me.rgunny.kachi.user.application.port.outbound.auth.AdminCredentialPersistencePort
import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.application.port.outbound.binding.ChannelBindingPersistencePort
import me.rgunny.kachi.user.application.port.outbound.subscription.SubscriptionPersistencePort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserRole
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
    private val passwordHashPort: PasswordHashPort,
    private val clock: Clock
) : SyncAdminAccountUseCase {

    @Transactional
    override fun sync(command: SyncAdminAccountCommand) {
        // 1. 설정의 이메일로 관리자를 찾아 잠그고, 없으면 만든다.
        val admin = findOrRegister(command.email)

        // 2. 비밀번호를 설정에 맞춘다.
        syncPassword(admin.id, command.password)

        // 3. 설정에 없는 관리자를 지운다.
        userPersistencePort.findAllByRole(UserRole.ADMIN)
            .filter { it.id != admin.id }
            .forEach { delete(it.id) }
    }

    private fun findOrRegister(email: Email): User {
        val existing = userPersistencePort.findByEmail(email)
            ?.let { userPersistencePort.findByIdForUpdate(it.id) }
            ?: return userPersistencePort.save(User.registerAdmin(email, Nickname.of(ADMIN_NICKNAME), Instant.now(clock)))
        if (existing.role != UserRole.ADMIN) {
            throw AdminEmailInUseException()
        }

        return existing
    }

    private fun syncPassword(userId: UserId, password: AdminPassword) {
        val credential = adminCredentialPersistencePort.findByUserIdForUpdate(userId)
        if (credential == null) {
            adminCredentialPersistencePort.save(AdminCredential.create(userId, passwordHashPort.hash(password)))
        } else if (!passwordHashPort.matches(password, credential.passwordHash)) {
            adminCredentialPersistencePort.save(credential.changePassword(passwordHashPort.hash(password)))
        }
    }

    private fun delete(userId: UserId) {
        adminCredentialPersistencePort.deleteByUserId(userId)
        subscriptionPersistencePort.deleteAllByUserId(userId)
        channelBindingPersistencePort.deleteAllByUserId(userId)
        userPersistencePort.deleteById(userId)
        log.info("Deleted admin account missing from settings userId={}", userId)
    }

    companion object {
        private val log = LoggerFactory.getLogger(AdminAccountService::class.java)

        private const val ADMIN_NICKNAME = "admin"
    }
}
