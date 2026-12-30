package me.rgunny.kachi.user.application.port.outbound.auth

import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.UserId

/**
 * 관리자 저장소의 출력 포트.
 */
interface AdminPersistencePort {

    /** 관리자의 식별자를 조회하는 함수(관리자가 없으면 null). */
    fun findId(): UserId?

    /**
     * lock 없이 관리자를 조회하는 함수(관리자가 없으면 null).
     *
     * 같은 트랜잭션에서 이어 부른 [findForUpdate]는 여기서 읽은 상태를 돌려준다.
     */
    fun find(): Admin?

    /**
     * 트랜잭션이 끝날 때까지 다른 [findForUpdate]를 기다리게 하는 조회 함수.
     *
     * 다른 트랜잭션이 먼저 커밋한 상태를 돌려준다.
     * 관리자가 없을 때 부르고 새로 저장하면 함께 뜬 인스턴스끼리 deadlock이 날 수 있다.
     */
    fun findForUpdate(): Admin?

    /**
     * 관리자를 새로 저장하거나 바꾸는 함수.
     *
     * 식별자가 다른 관리자가 이미 있으면 저장소 제약 위반으로 실패하고, 커밋할 때 드러날 수도 있다.
     * 다른 트랜잭션과 함께 새로 저장하면 deadlock으로 실패할 수도 있다.
     */
    fun save(admin: Admin)
}
