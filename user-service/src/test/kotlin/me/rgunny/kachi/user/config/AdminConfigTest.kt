package me.rgunny.kachi.user.config

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.user.application.port.inbound.admin.SyncAdminAccountUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.MutablePropertySources
import org.springframework.core.io.ClassPathResource
import org.springframework.dao.CannotAcquireLockException
import org.springframework.dao.DataIntegrityViolationException

@DisplayName("AdminConfig")
class AdminConfigTest {

    @ParameterizedTest
    @CsvSource("'',correct-password", "admin@kachi.com,correct-password", "kachi-ops,''", "kachi-ops,too-short")
    @DisplayName("로그인 아이디나 비밀번호가 비었거나 형식에 맞지 않으면 기동하지 않는다")
    fun rejectInvalidSettings(loginId: String, password: String) {
        assertFailsWith<IllegalArgumentException> {
            AdminConfig().adminAccountInitializer(AdminProperties(loginId, password), ConflictingSyncAdminAccountUseCase())
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["KACHI_ADMIN_LOGIN_ID", "KACHI_ADMIN_PASSWORD"])
    @DisplayName("로그인 아이디나 비밀번호의 환경변수가 없으면 기동하지 않는다")
    fun rejectMissingVariable(missing: String) {
        val variables = mapOf("KACHI_ADMIN_LOGIN_ID" to "kachi-ops", "KACHI_ADMIN_PASSWORD" to "correct-password")

        assertFailsWith<IllegalArgumentException> {
            AdminConfig().adminAccountInitializer(bindAdmin(variables - missing), ConflictingSyncAdminAccountUseCase())
        }
    }

    @Test
    @DisplayName("다른 인스턴스와 함께 관리자를 만들다가 deadlock과 중복 키로 차례로 실패해도 다시 맞춘다")
    fun retryWhenAnotherInstanceCreatedAdmin() {
        val useCase = ConflictingSyncAdminAccountUseCase(
            CannotAcquireLockException("deadlock"),
            DataIntegrityViolationException("uk_admins_singleton")
        )

        AdminConfig().adminAccountInitializer(AdminProperties("kachi-ops", "correct-password"), useCase)
            .run(DefaultApplicationArguments())

        assertEquals(3, useCase.calls)
    }

    @Test
    @DisplayName("동시에 만들어 생긴 실패가 아니면 다시 맞추지 않고 기동에 실패한다")
    fun failWithoutRetry() {
        val useCase = ConflictingSyncAdminAccountUseCase(IllegalStateException("관리자는 삭제되지 않습니다"))

        assertFailsWith<IllegalStateException> {
            AdminConfig().adminAccountInitializer(AdminProperties("kachi-ops", "correct-password"), useCase)
                .run(DefaultApplicationArguments())
        }

        assertEquals(1, useCase.calls)
    }

    /** [variables]를 유일한 환경변수 출처로 두고 `application.yaml`의 `kachi.admin`을 바인딩하는 함수. */
    private fun bindAdmin(variables: Map<String, Any>): AdminProperties {
        val sources = MutablePropertySources()
        sources.addFirst(MapPropertySource("variables", variables))
        YamlPropertySourceLoader().load("application", ClassPathResource("application.yaml"))
            .forEach { sources.addLast(it) }

        return Binder(ConfigurationPropertySources.from(sources), PropertySourcesPlaceholdersResolver(sources))
            .bind("kachi.admin", Bindable.of(AdminProperties::class.java))
            .get()
    }

    /** 호출마다 [failures]를 차례로 던지고, 다 던진 뒤에는 성공하는 가짜 유스케이스. */
    private class ConflictingSyncAdminAccountUseCase(private vararg val failures: Exception) : SyncAdminAccountUseCase {

        var calls = 0

        override fun sync(command: SyncAdminAccountCommand) {
            failures.getOrNull(calls++)?.let { throw it }
        }
    }
}
