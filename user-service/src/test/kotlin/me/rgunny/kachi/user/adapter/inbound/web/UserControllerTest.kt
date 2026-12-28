package me.rgunny.kachi.user.adapter.inbound.web

import me.rgunny.kachi.user.adapter.inbound.web.security.AuthenticatedUser
import me.rgunny.kachi.user.application.port.inbound.user.model.DeactivateUserCommand
import me.rgunny.kachi.user.application.port.inbound.user.DeactivateUserUseCase
import me.rgunny.kachi.user.application.port.inbound.user.model.GetUserQuery
import me.rgunny.kachi.user.application.port.inbound.user.model.GetUserResult
import me.rgunny.kachi.user.application.port.inbound.user.GetUserUseCase
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserRole
import me.rgunny.kachi.user.domain.UserStatus
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import java.util.UUID
import kotlin.test.assertEquals

@DisplayName("UserController")
class UserControllerTest {
    private val userId = UserId.of(UUID.randomUUID())
    private val registeredAt = UserTestFixture.NOW

    @Nested
    @DisplayName("getMe()")
    inner class GetMe {

        @Test
        @DisplayName("인증 사용자 기준 내 정보를 조회한다")
        fun getMe() {
            val getUseCase = FakeGetUserUseCase()
            val controller = UserController(getUseCase, FakeDeactivateUserUseCase())
            val authenticatedUser = AuthenticatedUser(
                userId = userId,
                role = UserRole.USER
            )

            val response = controller.getMe(authenticatedUser)

            assertEquals(HttpStatus.OK, response.statusCode)
            assertEquals(true, response.body?.success)
            assertEquals(null, response.body?.error)
            assertEquals(userId, getUseCase.query.userId)
            assertEquals(userId.value.toString(), response.body?.data?.id)
            assertEquals("rgunny@kachi.com", response.body?.data?.email)
            assertEquals("rgunny", response.body?.data?.nickname)
            assertEquals("ACTIVE", response.body?.data?.status)
            assertEquals("USER", response.body?.data?.role)
            assertEquals("GOOGLE", response.body?.data?.authProvider)
            assertEquals(registeredAt, response.body?.data?.registeredAt)
        }
    }

    @Nested
    @DisplayName("deactivateMe()")
    inner class DeactivateMe {

        @Test
        @DisplayName("인증 사용자 기준 탈퇴 요청을 처리한다")
        fun deactivateMe() {
            val deactivateUseCase = FakeDeactivateUserUseCase()
            val controller = UserController(
                getUserUseCase = FakeGetUserUseCase(),
                deactivateUserUseCase = deactivateUseCase
            )
            val authenticatedUser = AuthenticatedUser(
                userId = userId,
                role = UserRole.USER
            )

            val response = controller.deactivateMe(authenticatedUser)

            assertEquals(HttpStatus.OK, response.statusCode)
            assertEquals(true, response.body?.success)
            assertEquals(null, response.body?.error)
            assertEquals(null, response.body?.data)
            assertEquals(userId, deactivateUseCase.command.userId)
        }
    }

    private inner class FakeGetUserUseCase : GetUserUseCase {
        lateinit var query: GetUserQuery

        override fun get(query: GetUserQuery): GetUserResult {
            this.query = query

            return GetUserResult(
                id = query.userId,
                email = "rgunny@kachi.com",
                nickname = "rgunny",
                status = UserStatus.ACTIVE,
                role = UserRole.USER,
                authProvider = AuthProvider.GOOGLE,
                registeredAt = registeredAt
            )
        }
    }

    private class FakeDeactivateUserUseCase : DeactivateUserUseCase {
        lateinit var command: DeactivateUserCommand

        override fun deactivate(command: DeactivateUserCommand) {
            this.command = command
        }
    }
}
