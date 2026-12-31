package me.rgunny.kachi.user.adapter.outbound.persistence.auth

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.PasswordHash
import me.rgunny.kachi.user.domain.UserId

/**
 * `admins` 테이블(행을 하나로 제한하는 `singleton` 컬럼은 DB의 기본값으로 채움).
 */
@Entity
@Table(name = "admins")
class AdminJpaEntity(

    @Id
    @Column(name = "id", nullable = false, columnDefinition = "BINARY(16)")
    val id: UUID,

    @Column(name = "login_id", nullable = false, length = 50)
    val loginId: String,

    @Column(name = "password_hash", nullable = false, length = 255)
    val passwordHash: String,

    @Column(name = "login_version", nullable = false)
    val loginVersion: Int,

    @Column(name = "attempt_count", nullable = false)
    val attemptCount: Int,

    @Column(name = "locked_until")
    val lockedUntil: Instant?
) {

    companion object {
        fun from(admin: Admin): AdminJpaEntity {
            return AdminJpaEntity(
                id = admin.id.value,
                loginId = admin.loginId.value,
                passwordHash = admin.passwordHash.value,
                loginVersion = admin.loginVersion,
                attemptCount = admin.attemptCount,
                lockedUntil = admin.lockedUntil
            )
        }
    }

    fun toDomain(): Admin {
        return Admin.restore(
            id = UserId.of(id),
            loginId = AdminLoginId.of(loginId),
            passwordHash = PasswordHash.of(passwordHash),
            loginVersion = loginVersion,
            attemptCount = attemptCount,
            lockedUntil = lockedUntil
        )
    }
}
