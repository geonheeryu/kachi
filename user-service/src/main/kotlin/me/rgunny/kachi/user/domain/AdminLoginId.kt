package me.rgunny.kachi.user.domain

/**
 * 관리자가 로그인할 때 쓰는 아이디.
 *
 * 악센트만 다른 글자를 같은 값으로 비교하는 collation(`utf8mb4_unicode_ci`)으로 저장하므로 ASCII 글자만 받는다.
 */
@JvmInline
value class AdminLoginId private constructor(
    val value: String
) {
    companion object {
        private const val MAX_LENGTH = 50
        private val FORMAT = Regex("[A-Za-z0-9._-]+")

        fun of(value: String): AdminLoginId {
            val trimmed = value.trim()

            require(FORMAT.matches(trimmed)) { "로그인 아이디는 영문자, 숫자, '.', '_', '-'로만 이루어져야 합니다" }
            require(trimmed.length <= MAX_LENGTH) { "로그인 아이디는 ${MAX_LENGTH}자 이하여야 합니다" }

            return AdminLoginId(trimmed.lowercase())
        }
    }
}
