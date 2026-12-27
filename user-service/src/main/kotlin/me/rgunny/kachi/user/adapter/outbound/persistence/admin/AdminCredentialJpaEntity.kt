package me.rgunny.kachi.user.adapter.outbound.persistence.admin

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.PasswordHash
import me.rgunny.kachi.user.domain.UserId

/**
 * `admin_credentials` 테이블.
 */
@Entity
@Table(name = "admin_credentials")
class AdminCredentialJpaEntity(

    @Id
    @Column(name = "user_id", nullable = false, columnDefinition = "BINARY(16)")
    val userId: UUID,

    @Column(name = "password_hash", nullable = false, length = 255)
    val passwordHash: String,

    @Column(name = "attempt_count", nullable = false)
    val attemptCount: Int,

    @Column(name = "locked_until")
    val lockedUntil: Instant?
) {

    companion object {
        fun from(credential: AdminCredential): AdminCredentialJpaEntity {
            return AdminCredentialJpaEntity(
                userId = credential.userId.value,
                passwordHash = credential.passwordHash.value,
                attemptCount = credential.attemptCount,
                lockedUntil = credential.lockedUntil
            )
        }
    }

    fun toDomain(): AdminCredential {
        return AdminCredential.restore(
            userId = UserId.of(userId),
            passwordHash = PasswordHash.of(passwordHash),
            attemptCount = attemptCount,
            lockedUntil = lockedUntil
        )
    }
}
