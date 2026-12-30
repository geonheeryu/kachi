package me.rgunny.kachi.user.application.token

import java.security.SecureRandom
import java.util.Base64

/**
 * 소셜 로그인 결과를 gateway에 넘기는 일회용 코드.
 */
class LoginCode private constructor(
    val value: String
) {

    override fun toString(): String = "LoginCode(****)"

    companion object {
        private const val CODE_BYTES = 32
        private val random = SecureRandom()
        private val encoder = Base64.getUrlEncoder().withoutPadding()

        fun issue(): LoginCode {
            return LoginCode(encoder.encodeToString(ByteArray(CODE_BYTES).also(random::nextBytes)))
        }
    }
}
