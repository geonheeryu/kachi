package me.rgunny.kachi.user.domain

import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@DisplayName("User")
class UserTest {

    private val email = Email.of("rgunny@kachi.com")
    private val nickname = Nickname.of("rgunny")
    private val registeredAt = UserTestFixture.NOW

    @Nested
    @DisplayName("register()")
    inner class Register {

        @Test
        @DisplayName("사용자를 등록하면 활성 상태와 기본 권한을 가진다")
        fun registerCreatesActiveUserWithDefaultRole() {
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
            assertEquals(UserRole.USER, user.role)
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
    @DisplayName("registerAdmin()")
    inner class RegisterAdmin {

        @Test
        @DisplayName("관리자를 등록하면 활성 상태의 LOCAL 사용자가 된다")
        fun registerAdminCreatesLocalUser() {
            val admin = User.registerAdmin(email, nickname, registeredAt)

            assertEquals(email, admin.email)
            assertEquals(nickname, admin.nickname)
            assertEquals(UserStatus.ACTIVE, admin.status)
            assertEquals(UserRole.ADMIN, admin.role)
            assertEquals(AuthProvider.LOCAL, admin.authProvider)
            assertNull(admin.providerUserId)
            assertEquals(registeredAt, admin.registeredAt)
        }
    }

    @Nested
    @DisplayName("canWithdraw()")
    inner class CanWithdraw {

        @Test
        @DisplayName("관리자는 탈퇴할 수 없고 일반 사용자는 탈퇴할 수 있다")
        fun rejectOnlyAdmin() {
            val admin = User.registerAdmin(email, nickname, registeredAt)
            val user = User.register(email, nickname, AuthProvider.LOCAL, null, registeredAt)

            assertFalse(admin.canWithdraw())
            assertTrue(user.canWithdraw())
        }
    }

    @Nested
    @DisplayName("restore()")
    inner class Restore {

        @Test
        @DisplayName("소셜 계정은 관리자로 복원할 수 없다")
        fun rejectOAuthAdmin() {
            assertFailsWith<IllegalArgumentException> {
                User.restore(
                    id = UserId.newId(),
                    email = email,
                    nickname = nickname,
                    status = UserStatus.ACTIVE,
                    role = UserRole.ADMIN,
                    authProvider = AuthProvider.GOOGLE,
                    providerUserId = ProviderUserId.of("google-123"),
                    registeredAt = registeredAt,
                    lastLoginAt = null,
                    deactivatedAt = null
                )
            }
        }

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
                role = UserRole.ADMIN,
                authProvider = AuthProvider.LOCAL,
                providerUserId = null,
                registeredAt = registeredAt,
                lastLoginAt = lastLoginAt,
                deactivatedAt = deactivatedAt
            )

            assertEquals(id, user.id)
            assertEquals(UserStatus.DELETED, user.status)
            assertEquals(UserRole.ADMIN, user.role)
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
                role = UserRole.USER,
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
                role = UserRole.USER,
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
            role = UserRole.USER,
            authProvider = AuthProvider.GOOGLE,
            providerUserId = ProviderUserId.of("google-123"),
            registeredAt = registeredAt,
            lastLoginAt = null,
            deactivatedAt = registeredAt.plus(Duration.ofHours(2))
        )
    }
}
