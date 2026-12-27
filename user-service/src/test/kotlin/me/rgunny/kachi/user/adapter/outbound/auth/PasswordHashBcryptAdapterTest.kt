package me.rgunny.kachi.user.adapter.outbound.auth

import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.user.domain.AdminPassword
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("PasswordHashBcryptAdapter")
class PasswordHashBcryptAdapterTest {

    private val hasher = PasswordHashBcryptAdapter()
    private val password = AdminPassword.of("correct horse battery")

    @Test
    @DisplayName("strength 12의 bcrypt로 해시하고, 같은 비밀번호만 맞다고 답한다")
    fun hashAndMatch() {
        val hash = hasher.hash(password)

        assertTrue(hash.value.startsWith("{bcrypt}$2a$12$"))
        assertTrue(hasher.matches(password, hash))
        assertFalse(hasher.matches(AdminPassword.of("correct horse batterY"), hash))
        assertNotEquals(hash.value, hasher.hash(password).value)
    }
}
