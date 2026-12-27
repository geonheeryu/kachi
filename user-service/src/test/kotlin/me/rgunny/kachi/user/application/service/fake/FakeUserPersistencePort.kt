package me.rgunny.kachi.user.application.service.fake

import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserRole

/**
 * 메모리 사용자 저장소.
 *
 * `findByAuthProviderAndProviderUserId`와 `existsByEmail`은 호출되지 않으므로 빈 응답이다.
 */
class FakeUserPersistencePort(
    users: Map<UserId, User>
) : UserPersistencePort {

    private val users = users.toMutableMap()

    override fun findById(userId: UserId): User? = users[userId]

    override fun findByIdForUpdate(userId: UserId): User? = users[userId]

    override fun findByAuthProviderAndProviderUserId(authProvider: AuthProvider, providerUserId: ProviderUserId): User? = null

    override fun findByEmail(email: Email): User? = users.values.find { it.email == email }

    override fun existsByEmail(email: Email): Boolean = false

    override fun findAllByRole(role: UserRole): List<User> = users.values.filter { it.role == role }

    override fun save(user: User): User = user.also { users[it.id] = it }

    override fun deleteById(userId: UserId) {
        users.remove(userId)
    }
}
