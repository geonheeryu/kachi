package me.rgunny.kachi.user.application.service.fake

import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.PasswordHash

/**
 * 비밀번호를 그대로 해시로 쓰는 가짜 해시.
 */
class FakePasswordHashPort : PasswordHashPort {

    override fun hash(password: AdminPassword): PasswordHash = PasswordHash.of("{fake}${password.value}")

    override fun matches(password: AdminPassword, hash: PasswordHash): Boolean = hash(password) == hash
}
