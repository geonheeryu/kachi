package me.rgunny.kachi.user.application.port.outbound.auth

import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.UserId

/**
 * 관리자 로그인 정보 저장소의 출력 포트.
 */
interface AdminCredentialPersistencePort {

    /**
     * 트랜잭션이 끝날 때까지 같은 관리자의 다른 [findByUserIdForUpdate]를 기다리게 하는 조회 함수.
     *
     * 다른 트랜잭션이 먼저 커밋한 상태를 돌려준다.
     */
    fun findByUserIdForUpdate(userId: UserId): AdminCredential?

    fun save(credential: AdminCredential)

    fun deleteByUserId(userId: UserId)
}
