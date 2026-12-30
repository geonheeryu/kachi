package me.rgunny.kachi.gateway.adapter.inbound.web.login

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * 로그인 코드를 로그인한 브라우저에 묶는 난수.
 */
class BrowserKey private constructor(
    val value: String
) {

    /** user-service에 보낼 SHA-256을 padding 없는 base64url로 적는 함수. */
    fun hash(): String {
        return encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(value.toByteArray()))
    }

    override fun toString(): String = "BrowserKey(****)"

    companion object {

        private const val KEY_BYTES = 32
        private val random = SecureRandom()
        private val encoder = Base64.getUrlEncoder().withoutPadding()

        /** 추측할 수 없는 새 난수를 만드는 함수. */
        fun issue(): BrowserKey {
            return BrowserKey(encoder.encodeToString(ByteArray(KEY_BYTES).also(random::nextBytes)))
        }
    }
}
