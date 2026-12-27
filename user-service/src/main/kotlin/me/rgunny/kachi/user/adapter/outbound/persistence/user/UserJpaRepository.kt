package me.rgunny.kachi.user.adapter.outbound.persistence.user

import jakarta.persistence.LockModeType
import java.util.UUID
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.UserRole
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface UserJpaRepository : JpaRepository<UserJpaEntity, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserJpaEntity u where u.id = :id")
    fun findByIdForUpdate(@Param("id") id: UUID): UserJpaEntity?

    fun findByAuthProviderAndProviderUserId(authProvider: AuthProvider, providerUserId: String): UserJpaEntity?

    fun findByEmail(email: String): UserJpaEntity?

    fun existsByEmail(email: String): Boolean

    fun findAllByRole(role: UserRole): List<UserJpaEntity>

    @Modifying
    @Query("delete from UserJpaEntity u where u.id = :id")
    fun deleteByUserId(@Param("id") id: UUID)
}
