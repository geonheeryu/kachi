package me.rgunny.kachi.user.application.port.outbound.user

import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserRole

/** 사용자 저장소 접근을 application 계층에 제공하는 출력 포트 */
interface UserPersistencePort {

    fun findById(userId: UserId): User?

    /**
     * 트랜잭션이 끝날 때까지 같은 사용자의 다른 [findByIdForUpdate]를 기다리게 하는 조회 함수.
     *
     * 다른 트랜잭션이 먼저 커밋한 상태를 돌려준다.
     */
    fun findByIdForUpdate(userId: UserId): User?

    fun findByAuthProviderAndProviderUserId(authProvider: AuthProvider, providerUserId: ProviderUserId): User?

    fun findByEmail(email: Email): User?

    fun existsByEmail(email: Email): Boolean

    fun findAllByRole(role: UserRole): List<User>

    fun save(user: User): User

    /**
     * 사용자의 행만 지우는 함수.
     *
     * 관리자 로그인 정보가 남아 있으면 실패하고, 구독과 채널 바인딩은 남아 있어도 오류가 나지 않는다.
     */
    fun deleteById(userId: UserId)
}
