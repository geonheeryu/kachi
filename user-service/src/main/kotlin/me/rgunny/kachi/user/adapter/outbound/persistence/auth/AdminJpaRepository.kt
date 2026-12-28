package me.rgunny.kachi.user.adapter.outbound.persistence.auth

import jakarta.persistence.LockModeType
import java.util.UUID
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

/**
 * `admins` 테이블 Spring Data 저장소.
 */
interface AdminJpaRepository : JpaRepository<AdminJpaEntity, UUID> {

    @Query("select a.id from AdminJpaEntity a")
    fun findAdminId(): UUID?

    @Query("select a from AdminJpaEntity a")
    fun findAdmin(): AdminJpaEntity?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AdminJpaEntity a")
    fun findForUpdate(): AdminJpaEntity?
}
