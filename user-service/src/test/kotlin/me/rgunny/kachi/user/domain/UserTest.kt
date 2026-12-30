package me.rgunny.kachi.user.domain

import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@DisplayName("User")
class UserTest {

    private val email = Email.of("rgunny@kachi.com")
    private val nickname = Nickname.of("rgunny")
    private val registeredAt = UserTestFixture.NOW

    @Nested
    @DisplayName("register()")
    inner class Register {

        @Test
        @DisplayName("사용자를 등록하면 활성 상태가 된다")
        fun registerCreatesActiveUser() {
            val user = User.register(
                email = email,
                nickname = nickname,
                authProvider = AuthProvider.GOOGLE,
                providerUserId = ProviderUserId.of("google-123"),
                registeredAt = registeredAt
            )

            assertNotNull(user.id.value)
            assertEquals(email, user.email)
            assertEquals(nickname, user.nickname)
            assertEquals(UserStatus.ACTIVE, user.status)
            assertEquals(AuthProvider.GOOGLE, user.authProvider)
            assertEquals(ProviderUserId.of("google-123"), user.providerUserId)
            assertEquals(registeredAt, user.registeredAt)
            assertNull(user.lastLoginAt)
            assertNull(user.deactivatedAt)
        }

        @Test
        @DisplayName("OAuth 사용자는 provider 사용자 ID가 필요하다")
        fun rejectOAuthUserWithoutProviderUserId() {
            assertFailsWith<IllegalArgumentException> {
                User.register(
                    email = email,
                    nickname = nickname,
                    authProvider = AuthProvider.GOOGLE,
                    providerUserId = null,
                    registeredAt = registeredAt
                )
            }
        }

        @Test
        @DisplayName("LOCAL 사용자는 provider 사용자 ID를 가질 수 없다")
        fun rejectLocalUserWithProviderUserId() {
            assertFailsWith<IllegalArgumentException> {
                User.register(
                    email = email,
                    nickname = nickname,
                    authProvider = AuthProvider.LOCAL,
                    providerUserId = ProviderUserId.of("local-123"),
                    registeredAt = registeredAt
                )
            }
        }
    }

    @Nested
    @DisplayName("restore()")
    inner class Restore {

        @Test
        @DisplayName("사용자를 복원하면 저장된 상태를 그대로 가진다")
        fun restoreRebuildsUserFromPersistedState() {
            val id = UserId.of(UUID.randomUUID())
            val lastLoginAt = registeredAt.plus(Duration.ofHours(1))
            val deactivatedAt = registeredAt.plus(Duration.ofHours(2))

            val user = User.restore(
                id = id,
                email = email,
                nickname = nickname,
                status = UserStatus.DELETED,
                authProvider = AuthProvider.LOCAL,
                providerUserId = null,
                registeredAt = registeredAt,
                lastLoginAt = lastLoginAt,
                deactivatedAt = deactivatedAt
            )

            assertEquals(id, user.id)
            assertEquals(UserStatus.DELETED, user.status)
            assertEquals(AuthProvider.LOCAL, user.authProvider)
            assertEquals(registeredAt, user.registeredAt)
            assertEquals(lastLoginAt, user.lastLoginAt)
            assertEquals(deactivatedAt, user.deactivatedAt)
        }
    }

    @Nested
    @DisplayName("activate()")
    inner class Activate {

        @Test
        @DisplayName("휴면 사용자를 활성화하면 활성 상태가 되고 탈퇴 시간이 제거된다")
        fun activateInactiveUser() {
            val inactiveUser = User.restore(
                id = UserId.of(UUID.randomUUID()),
                email = email,
                nickname = nickname,
                status = UserStatus.INACTIVE,
                authProvider = AuthProvider.NAVER,
                providerUserId = ProviderUserId.of("naver-123"),
                registeredAt = registeredAt,
                lastLoginAt = registeredAt.plus(Duration.ofHours(1)),
                deactivatedAt = registeredAt.plus(Duration.ofHours(2))
            )

            val activatedUser = inactiveUser.activate()

            assertEquals(UserStatus.ACTIVE, activatedUser.status)
            assertEquals(inactiveUser.lastLoginAt, activatedUser.lastLoginAt)
            assertNull(activatedUser.deactivatedAt)
        }

        @Test
        @DisplayName("탈퇴 사용자는 활성화할 수 없다")
        fun rejectActivationOfDeletedUser() {
            val deletedUser = deletedUser()

            assertFailsWith<IllegalArgumentException> {
                deletedUser.activate()
            }
        }
    }

    @Nested
    @DisplayName("recordLogin()")
    inner class RecordLogin {

        @Test
        @DisplayName("활성 사용자는 로그인 시각을 기록할 수 있다")
        fun activeUserCanRecordLoginTime() {
            val user = activeUser()
            val loggedInAt = registeredAt.plus(Duration.ofHours(3))

            val loggedInUser = user.recordLogin(loggedInAt)

            assertEquals(loggedInAt, loggedInUser.lastLoginAt)
            assertEquals(UserStatus.ACTIVE, loggedInUser.status)
        }

        @Test
        @DisplayName("활성 상태가 아닌 사용자는 로그인 시각을 기록할 수 없다")
        fun rejectLoginTimeRecordOfNonActiveUser() {
            val inactiveUser = User.restore(
                id = UserId.of(UUID.randomUUID()),
                email = email,
                nickname = nickname,
                status = UserStatus.INACTIVE,
                authProvider = AuthProvider.KAKAO,
                providerUserId = ProviderUserId.of("kakao-123"),
                registeredAt = registeredAt,
                lastLoginAt = null,
                deactivatedAt = null
            )

            assertFailsWith<IllegalArgumentException> {
                inactiveUser.recordLogin(registeredAt.plus(Duration.ofHours(3)))
            }
        }
    }

    @Nested
    @DisplayName("deactivate()")
    inner class Deactivate {

        @Test
        @DisplayName("활성 사용자는 탈퇴할 수 있다")
        fun activeUserCanBeDeactivated() {
            val user = activeUser().recordLogin(registeredAt.plus(Duration.ofHours(3)))
            val deactivatedAt = registeredAt.plus(Duration.ofHours(4))

            val deactivatedUser = user.deactivate(deactivatedAt)

            assertEquals(UserStatus.DELETED, deactivatedUser.status)
            assertEquals(user.lastLoginAt, deactivatedUser.lastLoginAt)
            assertEquals(deactivatedAt, deactivatedUser.deactivatedAt)
        }

        @Test
        @DisplayName("탈퇴 사용자는 다시 탈퇴할 수 없다")
        fun rejectDeactivationOfDeletedUser() {
            val deletedUser = deletedUser()

            assertFailsWith<IllegalArgumentException> {
                deletedUser.deactivate(registeredAt.plus(Duration.ofHours(4)))
            }
        }
    }

    private fun activeUser(): User {
        return User.register(
            email = email,
            nickname = nickname,
            authProvider = AuthProvider.GOOGLE,
            providerUserId = ProviderUserId.of("google-123"),
            registeredAt = registeredAt
        )
    }

    private fun deletedUser(): User {
        return User.restore(
            id = UserId.of(UUID.randomUUID()),
            email = email,
            nickname = nickname,
            status = UserStatus.DELETED,
            authProvider = AuthProvider.GOOGLE,
            providerUserId = ProviderUserId.of("google-123"),
            registeredAt = registeredAt,
            lastLoginAt = null,
            deactivatedAt = registeredAt.plus(Duration.ofHours(2))
        )
    }
}
