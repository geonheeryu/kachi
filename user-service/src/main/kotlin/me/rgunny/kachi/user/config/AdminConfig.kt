package me.rgunny.kachi.user.config

import me.rgunny.kachi.user.application.port.inbound.admin.SyncAdminAccountUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.AdminPassword
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.dao.DataIntegrityViolationException

/**
 * 관리자를 맞추는 runner의 설정.
 */
@Configuration
@EnableConfigurationProperties(AdminProperties::class)
class AdminConfig {

    /**
     * 기동할 때 관리자를 설정에 맞추는 runner.
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    fun adminAccountInitializer(
        adminProperties: AdminProperties,
        syncAdminAccountUseCase: SyncAdminAccountUseCase
    ): ApplicationRunner {
        val command = SyncAdminAccountCommand(AdminLoginId.of(adminProperties.loginId), AdminPassword.of(adminProperties.password))

        return ApplicationRunner {
            try {
                syncAdminAccountUseCase.sync(command)
            } catch (_: DataIntegrityViolationException) {
                syncAdminAccountUseCase.sync(command)
            }
        }
    }
}
