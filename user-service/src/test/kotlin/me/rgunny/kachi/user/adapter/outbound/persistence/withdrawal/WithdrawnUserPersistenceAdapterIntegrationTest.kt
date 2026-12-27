package me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal

import kotlin.test.assertEquals
import kotlin.test.assertNull
import me.rgunny.kachi.user.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.user.adapter.outbound.persistence.user.UserPersistenceAdapter
import me.rgunny.kachi.user.domain.WithdrawnUser
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@DisplayName("WithdrawnUserPersistenceAdapter 통합 테스트")
class WithdrawnUserPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var withdrawnUserPersistenceAdapter: WithdrawnUserPersistenceAdapter

    @Autowired
    private lateinit var withdrawnUserJpaRepository: WithdrawnUserJpaRepository

    @Autowired
    private lateinit var userPersistenceAdapter: UserPersistenceAdapter

    @Test
    @DisplayName("사용자 행을 지워도 사용자 id와 탈퇴 일시는 저장되어 있다")
    fun keepAfterUserRowDeleted() {
        val user = userPersistenceAdapter.save(UserTestFixture.user())
        flushAndClear()

        withdrawnUserPersistenceAdapter.save(WithdrawnUser.create(user.id, UserTestFixture.NOW))
        userPersistenceAdapter.deleteById(user.id)
        flushAndClear()

        assertNull(userPersistenceAdapter.findById(user.id))
        val stored = withdrawnUserJpaRepository.findById(user.id.value).orElseThrow()
        assertEquals(UserTestFixture.NOW, stored.withdrawnAt)
    }
}
