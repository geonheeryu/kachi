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
    @DisplayName("다른 인스턴스가 관리자를 먼저 만들면 한 번 더 맞춘다")
    fun retryWhenAnotherInstanceCreatedAdmin() {
        val useCase = ConflictingSyncAdminAccountUseCase()

        AdminConfig().adminAccountInitializer(AdminProperties("kachi-ops", "correct-password"), useCase)
            .run(DefaultApplicationArguments())

        assertEquals(2, useCase.calls)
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

    /** 첫 호출만 저장소 제약에 걸리는 가짜 유스케이스. */
    private class ConflictingSyncAdminAccountUseCase : SyncAdminAccountUseCase {

        var calls = 0

        override fun sync(command: SyncAdminAccountCommand) {
            calls++
            if (calls == 1) {
                throw DataIntegrityViolationException("uk_admins_singleton")
            }
        }
    }
}
