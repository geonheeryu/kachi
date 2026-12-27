package me.rgunny.kachi.user.domain

import java.time.Duration
import java.time.Instant

/**
 * 관리자 한 명의 로그인 정보.
 */
class AdminCredential private constructor(
    val userId: UserId,
    val passwordHash: PasswordHash,
    /** 마지막 성공이나 거부 뒤에 비밀번호를 확인한 횟수. */
    val attemptCount: Int,
    /** 이 시각 전까지 로그인을 거부함(거부하지 않았으면 null). */
    val lockedUntil: Instant?
) {

    init {
        require(attemptCount in 0..MAX_ATTEMPTS) { "로그인 시도 횟수는 0에서 ${MAX_ATTEMPTS} 사이여야 합니다" }
        require((attemptCount == MAX_ATTEMPTS) == (lockedUntil != null)) { "거부 끝 시각은 시도 횟수를 다 썼을 때만 있어야 합니다" }
    }

    companion object {
        const val MAX_ATTEMPTS = 10
        val LOCK_DURATION: Duration = Duration.ofMinutes(15)

        fun create(userId: UserId, passwordHash: PasswordHash): AdminCredential {
            return AdminCredential(userId, passwordHash, attemptCount = 0, lockedUntil = null)
        }

        fun restore(
            userId: UserId,
            passwordHash: PasswordHash,
            attemptCount: Int,
            lockedUntil: Instant?
        ): AdminCredential {
            return AdminCredential(userId, passwordHash, attemptCount, lockedUntil)
        }
    }

    /**
     * 비밀번호를 확인하기 전에 시도 한 번을 세는 함수.
     *
     * 비밀번호를 확인하기 전에 저장해야 동시에 온 요청도 모두 횟수에 들어간다.
     */
    fun attempt(now: Instant): AdminCredential {
        check(!isLocked(now)) { "로그인을 거부하는 동안에는 시도를 셀 수 없습니다" }

        val attempts = if (attemptCount == MAX_ATTEMPTS) 1 else attemptCount + 1

        return AdminCredential(
            userId = userId,
            passwordHash = passwordHash,
            attemptCount = attempts,
            lockedUntil = if (attempts == MAX_ATTEMPTS) now.plus(LOCK_DURATION) else null
        )
    }

    fun succeed(): AdminCredential = create(userId, passwordHash)

    fun changePassword(passwordHash: PasswordHash): AdminCredential = create(userId, passwordHash)

    fun isLocked(now: Instant): Boolean = lockedUntil != null && now.isBefore(lockedUntil)
}
