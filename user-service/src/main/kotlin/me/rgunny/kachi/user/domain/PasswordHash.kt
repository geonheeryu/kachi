package me.rgunny.kachi.user.domain

/**
 * 비밀번호의 해시.
 *
 * 앞에 알고리즘의 이름이 붙는다(예: `{bcrypt}$2a$12$...`).
 */
class PasswordHash private constructor(
    val value: String
) {

    companion object {
        private const val MAX_LENGTH = 255
        private val FORMAT = Regex("\\{[A-Za-z0-9@.-]+}\\S+")

        fun of(value: String): PasswordHash {
            require(FORMAT.matches(value)) { "비밀번호 해시는 알고리즘의 이름으로 시작해야 합니다" }
            require(value.length <= MAX_LENGTH) { "비밀번호 해시는 ${MAX_LENGTH}자 이하여야 합니다" }

            return PasswordHash(value)
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PasswordHash) return false

        return value == other.value
    }

    override fun hashCode(): Int = value.hashCode()

    override fun toString(): String = "PasswordHash(****)"
}
