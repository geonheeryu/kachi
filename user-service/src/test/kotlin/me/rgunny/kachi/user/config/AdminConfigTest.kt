package me.rgunny.kachi.user.config

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.user.application.port.inbound.auth.SyncAdminAccountUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.SyncAdminAccountCommand
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.dao.DataIntegrityViolationException

@DisplayName("AdminConfig")
class AdminConfigTest {

    @ParameterizedTest
    @CsvSource("'',correct-password", "admin@kachi.com,''", "admin@kachi.com,too-short")
    @DisplayName("이메일이나 비밀번호가 비었거나 비밀번호가 짧으면 기동하지 않는다")
    fun rejectInvalidSettings(email: String, password: String) {
        assertFailsWith<IllegalArgumentException> {
            AdminConfig().adminAccountInitializer(AdminProperties(email, password), ConflictingSyncAdminAccountUseCase())
        }
    }

    @Test
    @DisplayName("다른 인스턴스가 관리자를 먼저 만들면 한 번 더 맞춘다")
    fun retryWhenAnotherInstanceCreatedAdmin() {
        val useCase = ConflictingSyncAdminAccountUseCase()

        AdminConfig().adminAccountInitializer(AdminProperties("admin@kachi.com", "correct-password"), useCase)
            .run(DefaultApplicationArguments())

        assertEquals(2, useCase.calls)
    }

    /** 첫 호출만 유일 제약에 걸리는 가짜 유스케이스. */
    private class ConflictingSyncAdminAccountUseCase : SyncAdminAccountUseCase {

        var calls = 0

        override fun sync(command: SyncAdminAccountCommand) {
            calls++
            if (calls == 1) {
                throw DataIntegrityViolationException("uk_users_email")
            }
        }
    }
}
