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
import org.springframework.core.retry.RetryPolicy
import org.springframework.core.retry.RetryTemplate
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.PessimisticLockingFailureException
import java.time.Duration

/**
 * 관리자를 맞추는 runner의 설정.
 */
@Configuration
@EnableConfigurationProperties(AdminProperties::class)
class AdminConfig {

    /**
     * 기동할 때 관리자를 설정에 맞추는 runner를 만드는 함수.
     *
     * 인스턴스 여러 대가 처음으로 함께 기동하면 한 대만 관리자를 만들고 나머지는 중복 키나 deadlock으로 실패한다.
     * deadlock으로 실패한 인스턴스는 다시 시도할 때 중복 키로 한 번 더 실패할 수 있다.
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    fun adminAccountInitializer(
        adminProperties: AdminProperties,
        syncAdminAccountUseCase: SyncAdminAccountUseCase
    ): ApplicationRunner {
        val command = SyncAdminAccountCommand(AdminLoginId.of(adminProperties.loginId), AdminPassword.of(adminProperties.password))

        val retry = RetryTemplate(
            RetryPolicy.builder()
                .includes(DataIntegrityViolationException::class.java, PessimisticLockingFailureException::class.java)
                .maxRetries(MAX_RETRIES)
                .delay(RETRY_DELAY)
                .build()
        )

        return ApplicationRunner { retry.invoke(Runnable { syncAdminAccountUseCase.sync(command) }) }
    }

    private companion object {
        const val MAX_RETRIES = 3L
        val RETRY_DELAY: Duration = Duration.ofMillis(100)
    }
}
