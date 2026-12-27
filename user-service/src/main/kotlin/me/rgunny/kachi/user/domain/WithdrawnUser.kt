package me.rgunny.kachi.user.domain

import java.time.Instant

/**
 * 탈퇴한 사용자의 식별자와 탈퇴 일시.
 */
class WithdrawnUser private constructor(
    val userId: UserId,
    val withdrawnAt: Instant
) {

    companion object {
        fun create(userId: UserId, withdrawnAt: Instant): WithdrawnUser {
            return WithdrawnUser(userId = userId, withdrawnAt = withdrawnAt)
        }
    }
}
