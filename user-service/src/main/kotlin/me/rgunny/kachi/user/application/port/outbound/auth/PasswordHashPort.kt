package me.rgunny.kachi.user.application.port.outbound.auth

import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.PasswordHash

/**
 * 비밀번호를 해시하고 해시와 비교하는 출력 포트.
 */
interface PasswordHashPort {

    /** 같은 비밀번호도 부를 때마다 다른 해시로 바꾸는 함수. */
    fun hash(password: AdminPassword): PasswordHash

    fun matches(password: AdminPassword, hash: PasswordHash): Boolean
}
