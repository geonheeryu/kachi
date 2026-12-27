package me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.user.domain.WithdrawnUser

/**
 * `withdrawn_users` 테이블.
 */
@Entity
@Table(name = "withdrawn_users")
class WithdrawnUserJpaEntity(

    @Id
    @Column(name = "user_id", nullable = false, columnDefinition = "BINARY(16)")
    val userId: UUID,

    @Column(name = "withdrawn_at", nullable = false)
    val withdrawnAt: Instant
) {

    companion object {
        fun from(withdrawnUser: WithdrawnUser): WithdrawnUserJpaEntity {
            return WithdrawnUserJpaEntity(
                userId = withdrawnUser.userId.value,
                withdrawnAt = withdrawnUser.withdrawnAt
            )
        }
    }
}
