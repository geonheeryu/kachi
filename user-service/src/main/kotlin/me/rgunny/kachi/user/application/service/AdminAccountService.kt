package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.port.inbound.admin.SyncAdminAccountUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand
import me.rgunny.kachi.user.application.port.outbound.auth.AdminPersistencePort
import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.domain.Admin
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 관리자를 설정에 맞추는 서비스.
 */
@Service
class AdminAccountService(
    private val adminPersistencePort: AdminPersistencePort,
    private val passwordHashPort: PasswordHashPort
) : SyncAdminAccountUseCase {

    @Transactional
    override fun sync(command: SyncAdminAccountCommand) {
        if (adminPersistencePort.findId() == null) {
            adminPersistencePort.save(Admin.create(command.loginId, passwordHashPort.hash(command.password)))
            return
        }

        val admin = checkNotNull(adminPersistencePort.findForUpdate()) { "관리자는 삭제되지 않습니다" }
        if (admin.loginId == command.loginId && passwordHashPort.matches(command.password, admin.passwordHash)) {
            return
        }

        adminPersistencePort.save(admin.changeLogin(command.loginId, passwordHashPort.hash(command.password)))
    }
}
