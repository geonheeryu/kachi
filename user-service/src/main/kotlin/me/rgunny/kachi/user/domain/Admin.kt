package me.rgunny.kachi.user.domain

import java.time.Duration
import java.time.Instant

/**
 * 운영 API를 부르는 관리자 계정.
 */
class Admin private constructor(
    val id: UserId,
    val loginId: AdminLoginId,
    val passwordHash: PasswordHash,
    /** 마지막 성공이나 거부 뒤에 비밀번호를 확인한 횟수. */
    val attemptCount: Int,
    /** 로그인 거부가 끝나는 시각(시도 횟수를 다 쓰지 않았으면 null). */
    val lockedUntil: Instant?
) {

    init {
        require(attemptCount in 0..MAX_ATTEMPTS) { "로그인 시도 횟수는 0에서 ${MAX_ATTEMPTS} 사이여야 합니다" }
        require((attemptCount == MAX_ATTEMPTS) == (lockedUntil != null)) { "거부 끝 시각은 시도 횟수를 다 썼을 때만 있어야 합니다" }
    }

    companion object {
        const val MAX_ATTEMPTS = 10
        val LOCK_DURATION: Duration = Duration.ofMinutes(15)

        fun create(loginId: AdminLoginId, passwordHash: PasswordHash): Admin {
            return Admin(
                id = UserId.newId(),
                loginId = loginId,
                passwordHash = passwordHash,
                attemptCount = 0,
                lockedUntil = null
            )
        }

        fun restore(
            id: UserId,
            loginId: AdminLoginId,
            passwordHash: PasswordHash,
            attemptCount: Int,
            lockedUntil: Instant?
        ): Admin {
            return Admin(
                id = id,
                loginId = loginId,
                passwordHash = passwordHash,
                attemptCount = attemptCount,
                lockedUntil = lockedUntil
            )
        }
    }

    /**
     * 비밀번호를 확인하기 전에 시도 한 번을 세는 함수.
     *
     * 비밀번호를 확인하기 전에 저장해야 동시에 온 요청도 모두 횟수에 들어간다.
     */
    fun attempt(now: Instant): Admin {
        check(!isLocked(now)) { "로그인을 거부하는 동안에는 시도를 셀 수 없습니다" }

        val attempts = if (attemptCount == MAX_ATTEMPTS) 1 else attemptCount + 1

        return copy(
            attemptCount = attempts,
            lockedUntil = if (attempts == MAX_ATTEMPTS) now.plus(LOCK_DURATION) else null
        )
    }

    fun succeed(): Admin = copy(attemptCount = 0, lockedUntil = null)

    fun changeLogin(loginId: AdminLoginId, passwordHash: PasswordHash): Admin {
        return copy(loginId = loginId, passwordHash = passwordHash, attemptCount = 0, lockedUntil = null)
    }

    fun isLocked(now: Instant): Boolean = lockedUntil != null && now.isBefore(lockedUntil)

    private fun copy(
        loginId: AdminLoginId = this.loginId,
        passwordHash: PasswordHash = this.passwordHash,
        attemptCount: Int,
        lockedUntil: Instant?
    ): Admin {
        return Admin(
            id = id,
            loginId = loginId,
            passwordHash = passwordHash,
            attemptCount = attemptCount,
            lockedUntil = lockedUntil
        )
    }
}
