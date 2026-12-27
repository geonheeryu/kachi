package me.rgunny.kachi.user.adapter.outbound.persistence.user

import jakarta.persistence.PersistenceException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.user.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@DisplayName("UserPersistenceAdapter 통합 테스트")
class UserPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {
    @Autowired
    private lateinit var userPersistenceAdapter: UserPersistenceAdapter

    private val registeredAt = UserTestFixture.NOW

    @Nested
    @DisplayName("save()")
    inner class Save {

        @Test
        @DisplayName("User 도메인을 MySQL에 저장하고 다시 조회한다")
        fun saveUserAndFindById() {
            val user = localUser(email = "rgunny@kachi.com")

            val savedUser = userPersistenceAdapter.save(user)
            flushAndClear()

            val foundUser = userPersistenceAdapter.findById(savedUser.id)

            assertNotNull(foundUser)
            assertEquals(savedUser.id, foundUser.id)
            assertEquals(Email.of("rgunny@kachi.com"), foundUser.email)
            assertEquals(Nickname.of("rgunny"), foundUser.nickname)
            assertEquals(AuthProvider.LOCAL, foundUser.authProvider)
        }

        @Test
        @DisplayName("email은 MySQL unique 제약으로 중복 저장할 수 없다")
        fun rejectDuplicateEmail() {
            userPersistenceAdapter.save(localUser(email = "rgunny@kachi.com", nickname = "rgunny"))
            userPersistenceAdapter.save(localUser(email = "rgunny@kachi.com", nickname = "gunny"))

            assertFailsWith<PersistenceException> {
                flushAndClear()
            }
        }

        @Test
        @DisplayName("소셜 계정의 권한은 MySQL check 제약으로 관리자가 될 수 없다")
        fun rejectOAuthAdmin() {
            val saved = userPersistenceAdapter.save(oauthUser("oauth@kachi.com", "google-12345"))
            flushAndClear()

            assertFailsWith<PersistenceException> {
                entityManager.createNativeQuery("update users set role = 'ADMIN' where id = :id")
                    .setParameter("id", saved.id.value)
                    .executeUpdate()
            }
        }
    }

    @Nested
    @DisplayName("findByEmail()")
    inner class FindByEmail {

        @Test
        @DisplayName("email로 User를 조회한다")
        fun findUser() {
            val saved = userPersistenceAdapter.save(localUser(email = "rgunny@kachi.com"))
            flushAndClear()

            assertEquals(saved.id, userPersistenceAdapter.findByEmail(Email.of("rgunny@kachi.com"))?.id)
            assertNull(userPersistenceAdapter.findByEmail(Email.of("none@kachi.com")))
        }
    }

    @Nested
    @DisplayName("deleteById()")
    inner class DeleteById {

        @Test
        @DisplayName("그 User만 지우고, 지운 email로 다시 저장할 수 있다")
        fun deleteOnlyUser() {
            val deleted = userPersistenceAdapter.save(localUser(email = "rgunny@kachi.com"))
            val other = userPersistenceAdapter.save(localUser(email = "other@kachi.com"))
            flushAndClear()

            userPersistenceAdapter.deleteById(deleted.id)
            val saved = userPersistenceAdapter.save(localUser(email = "rgunny@kachi.com"))
            flushAndClear()

            assertNull(userPersistenceAdapter.findById(deleted.id))
            assertNotNull(userPersistenceAdapter.findById(saved.id))
            assertNotNull(userPersistenceAdapter.findById(other.id))
        }
    }

    @Nested
    @DisplayName("findByAuthProviderAndProviderUserId()")
    inner class FindByAuthProviderAndProviderUserId {

        @Test
        @DisplayName("OAuth provider와 provider 사용자 ID로 User를 조회한다")
        fun findOAuthUser() {
            val user = oauthUser(
                email = "oauth@kachi.com",
                providerUserId = "google-12345"
            )

            val savedUser = userPersistenceAdapter.save(user)
            flushAndClear()

            val foundUser = userPersistenceAdapter.findByAuthProviderAndProviderUserId(
                authProvider = AuthProvider.GOOGLE,
                providerUserId = ProviderUserId.of("google-12345")
            )

            assertNotNull(foundUser)
            assertEquals(savedUser.id, foundUser.id)
            assertEquals(ProviderUserId.of("google-12345"), foundUser.providerUserId)
        }
    }

    @Nested
    @DisplayName("existsByEmail()")
    inner class ExistsByEmail {

        @Test
        @DisplayName("저장된 email 존재 여부를 MySQL에서 확인한다")
        fun existsByEmail() {
            userPersistenceAdapter.save(localUser(email = "rgunny@kachi.com"))
            flushAndClear()

            val exists = userPersistenceAdapter.existsByEmail(Email.of("rgunny@kachi.com"))

            assertTrue(exists)
        }
    }

    private fun localUser(
        email: String,
        nickname: String = "rgunny"
    ): User {
        return User.register(
            email = Email.of(email),
            nickname = Nickname.of(nickname),
            authProvider = AuthProvider.LOCAL,
            providerUserId = null,
            registeredAt = registeredAt
        )
    }

    private fun oauthUser(
        email: String,
        providerUserId: String
    ): User {
        return User.register(
            email = Email.of(email),
            nickname = Nickname.of("oauth-user"),
            authProvider = AuthProvider.GOOGLE,
            providerUserId = ProviderUserId.of(providerUserId),
            registeredAt = registeredAt
        )
    }
}
