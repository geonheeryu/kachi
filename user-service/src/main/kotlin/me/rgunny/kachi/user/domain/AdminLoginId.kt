package me.rgunny.kachi.user.domain

/**
 * 관리자가 로그인할 때 쓰는 아이디.
 */
@JvmInline
value class AdminLoginId private constructor(
    val value: String
) {
    companion object {
        private const val MAX_LENGTH = 50
        private val FORMAT = Regex("[a-z0-9._-]+")

        fun of(value: String): AdminLoginId {
            val normalized = value.trim().lowercase()

            require(FORMAT.matches(normalized)) { "로그인 아이디는 영문자, 숫자, '.', '_', '-'로만 이루어져야 합니다" }
            require(normalized.length <= MAX_LENGTH) { "로그인 아이디는 ${MAX_LENGTH}자 이하여야 합니다" }

            return AdminLoginId(normalized)
        }
    }
}
