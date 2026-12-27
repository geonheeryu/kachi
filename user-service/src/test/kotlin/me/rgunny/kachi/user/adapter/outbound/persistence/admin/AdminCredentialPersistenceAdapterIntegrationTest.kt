package me.rgunny.kachi.user.adapter.outbound.persistence.admin

import jakarta.persistence.PersistenceException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import me.rgunny.kachi.user.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.user.adapter.outbound.persistence.user.UserPersistenceAdapter
import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.PasswordHash
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@DisplayName("AdminCredentialPersistenceAdapter 통합 테스트")
class AdminCredentialPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adminCredentialPersistenceAdapter: AdminCredentialPersistenceAdapter

    @Autowired
    private lateinit var userPersistenceAdapter: UserPersistenceAdapter

    private val now = UserTestFixture.NOW
    private val hash = PasswordHash.of("{bcrypt}first")

    @Test
    @DisplayName("시도 횟수와 거부 끝 시각을 저장하고, 로그인에 성공하면 둘을 지운다")
    fun saveAttemptsAndClear() {
        val userId = saveAdmin()
        val locked = (1..10).fold(AdminCredential.create(userId, hash)) { credential, _ -> credential.attempt(now) }

        adminCredentialPersistenceAdapter.save(locked)
        flushAndClear()

        val found = assertNotNull(adminCredentialPersistenceAdapter.findByUserIdForUpdate(userId))
        assertEquals(hash.value, found.passwordHash.value)
        assertEquals(10, found.attemptCount)
        assertEquals(locked.lockedUntil, found.lockedUntil)

        adminCredentialPersistenceAdapter.save(found.succeed())
        flushAndClear()

        val cleared = assertNotNull(adminCredentialPersistenceAdapter.findByUserIdForUpdate(userId))
        assertEquals(0, cleared.attemptCount)
        assertNull(cleared.lockedUntil)
    }

    @Test
    @DisplayName("없는 사용자의 로그인 정보는 저장할 수 없다")
    fun rejectUnknownUser() {
        adminCredentialPersistenceAdapter.save(AdminCredential.create(UserId.newId(), hash))

        assertFailsWith<PersistenceException> {
            flushAndClear()
        }
    }

    @Test
    @DisplayName("로그인 정보를 지우면 사용자도 지울 수 있다")
    fun deleteBeforeUser() {
        val userId = saveAdmin()
        adminCredentialPersistenceAdapter.save(AdminCredential.create(userId, hash))
        flushAndClear()

        adminCredentialPersistenceAdapter.deleteByUserId(userId)
        userPersistenceAdapter.deleteById(userId)

        assertNull(adminCredentialPersistenceAdapter.findByUserIdForUpdate(userId))
        assertNull(userPersistenceAdapter.findById(userId))
    }

    private fun saveAdmin(): UserId {
        return userPersistenceAdapter.save(User.registerAdmin(Email.of("admin@kachi.com"), Nickname.of("admin"), now)).id
    }
}
