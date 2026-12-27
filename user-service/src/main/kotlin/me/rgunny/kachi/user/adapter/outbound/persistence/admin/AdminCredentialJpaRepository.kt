package me.rgunny.kachi.user.adapter.outbound.persistence.admin

import jakarta.persistence.LockModeType
import java.util.UUID
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

/**
 * `admin_credentials` 테이블 Spring Data 저장소.
 */
interface AdminCredentialJpaRepository : JpaRepository<AdminCredentialJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from AdminCredentialJpaEntity c where c.userId = :userId")
    fun findByUserIdForUpdate(@Param("userId") userId: UUID): AdminCredentialJpaEntity?

    @Modifying
    @Query("delete from AdminCredentialJpaEntity c where c.userId = :userId")
    fun deleteByUserId(@Param("userId") userId: UUID)
}
