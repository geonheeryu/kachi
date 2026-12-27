package me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal

import java.util.UUID
import org.springframework.data.jpa.repository.JpaRepository

/**
 * `withdrawn_users` 테이블 Spring Data 저장소.
 */
interface WithdrawnUserJpaRepository : JpaRepository<WithdrawnUserJpaEntity, UUID>
