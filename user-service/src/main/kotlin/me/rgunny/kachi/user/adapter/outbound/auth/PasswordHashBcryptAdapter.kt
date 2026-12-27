package me.rgunny.kachi.user.adapter.outbound.auth

import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.PasswordHash
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.DelegatingPasswordEncoder
import org.springframework.stereotype.Component

/**
 * 비밀번호를 bcrypt로 해시하고 해시와 비교하는 출력 어댑터.
 */
@Component
class PasswordHashBcryptAdapter : PasswordHashPort {

    private val encoder = DelegatingPasswordEncoder(BCRYPT, mapOf(BCRYPT to BCryptPasswordEncoder(BCRYPT_STRENGTH)))

    override fun hash(password: AdminPassword): PasswordHash {
        return PasswordHash.of(checkNotNull(encoder.encode(password.value)))
    }

    override fun matches(password: AdminPassword, hash: PasswordHash): Boolean {
        return encoder.matches(password.value, hash.value)
    }

    private companion object {
        const val BCRYPT = "bcrypt"
        const val BCRYPT_STRENGTH = 12
    }
}
