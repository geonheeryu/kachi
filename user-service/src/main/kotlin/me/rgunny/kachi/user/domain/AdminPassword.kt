package me.rgunny.kachi.user.domain

/**
 * 해시하기 전의 관리자 비밀번호.
 */
class AdminPassword private constructor(
    val value: String
) {

    companion object {
        /** 비밀번호만으로 인증할 때의 최소 길이(NIST SP 800-63B-4 3.1.1.2). */
        private const val MIN_LENGTH = 15

        /** bcrypt가 읽는 입력의 상한. */
        private const val MAX_BYTES = 72

        fun of(value: String): AdminPassword {
            require(value.codePointCount(0, value.length) >= MIN_LENGTH) { "관리자 비밀번호는 ${MIN_LENGTH}자 이상이어야 합니다" }
            require(value.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "관리자 비밀번호는 ${MAX_BYTES}바이트 이하여야 합니다" }

            return AdminPassword(value)
        }
    }

    override fun toString(): String = "AdminPassword(****)"
}
