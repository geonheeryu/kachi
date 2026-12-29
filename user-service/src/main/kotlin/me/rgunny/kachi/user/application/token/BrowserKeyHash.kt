package me.rgunny.kachi.user.application.token

import java.security.MessageDigest
import java.util.Base64

/**
 * 로그인한 브라우저의 쿠키에 있는 난수의 SHA-256 해시.
 *
 * 표기는 padding 없는 base64url이다.
 */
@JvmInline
value class BrowserKeyHash private constructor(
    val value: String
) {

    /** [browserKey]가 이 해시의 난수인지 답하는 함수. */
    fun matches(browserKey: String): Boolean {
        return MessageDigest.isEqual(value.toByteArray(), hash(browserKey).toByteArray())
    }

    companion object {
        private val FORMAT = Regex("[A-Za-z0-9_-]{43}")

        fun of(value: String): BrowserKeyHash {
            require(FORMAT.matches(value)) { "브라우저 난수의 해시는 SHA-256의 base64url 표기여야 합니다" }

            return BrowserKeyHash(value)
        }

        private fun hash(browserKey: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(browserKey.toByteArray())

            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }
    }
}
