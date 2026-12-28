package me.rgunny.kachi.user.fake

import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.PasswordHash

/**
 * 비밀번호를 그대로 해시로 쓰고 비교한 횟수를 세는 가짜 해시.
 */
class FakePasswordHashPort(
    /** 비교할 때마다 부르는 함수. */
    private val onMatch: () -> Unit = {}
) : PasswordHashPort {

    var matchCount = 0
        private set

    override fun hash(password: AdminPassword): PasswordHash = PasswordHash.of("{fake}${password.value}")

    override fun matches(password: AdminPassword, hash: PasswordHash): Boolean {
        matchCount++
        onMatch()

        return hash(password) == hash
    }
}
