package me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal

import jakarta.persistence.PersistenceException
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.user.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.user.domain.KakaoUnlinkRequest
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.WithdrawnUser
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate

@DisplayName("KakaoUnlinkRequestPersistenceAdapter 통합 테스트")
class KakaoUnlinkRequestPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var kakaoUnlinkRequestPersistenceAdapter: KakaoUnlinkRequestPersistenceAdapter

    @Autowired
    private lateinit var withdrawnUserPersistenceAdapter: WithdrawnUserPersistenceAdapter

    @Autowired
    private lateinit var withdrawnUserJpaRepository: WithdrawnUserJpaRepository

    @Autowired
    private lateinit var transactionManager: PlatformTransactionManager

    private val now = UserTestFixture.NOW

    @Nested
    @DisplayName("save()")
    inner class Save {

        @Test
        @DisplayName("탈퇴한 사용자의 카카오 회원번호와 탈퇴 일시를 저장한다")
        fun saveRequest() {
            val request = saveRequest("1001")
            flushAndClear()

            val found = assertNotNull(kakaoUnlinkRequestPersistenceAdapter.findOldest(after = null, limit = 10).singleOrNull())

            assertEquals(request.userId, found.userId)
            assertEquals(ProviderUserId.of("1001"), found.kakaoMemberId)
            assertEquals(now, found.requestedAt)
        }

        @Test
        @DisplayName("탈퇴한 사용자를 저장하지 않으면 대기를 저장할 수 없다")
        fun rejectWithoutWithdrawnUser() {
            kakaoUnlinkRequestPersistenceAdapter.save(KakaoUnlinkRequest.create(UserId.newId(), ProviderUserId.of("1001"), now))

            assertFailsWith<PersistenceException> { flushAndClear() }
        }

        @Test
        @DisplayName("같은 카카오 회원번호의 대기는 두 개 저장할 수 없다")
        fun rejectDuplicateMemberId() {
            saveRequest("1001")
            saveRequest("1001")

            assertFailsWith<PersistenceException> { flushAndClear() }
        }
    }

    @Nested
    @DisplayName("findOldest()")
    inner class FindOldest {

        @Test
        @DisplayName("오래된 대기부터 나누어 읽고, 탈퇴 일시가 같은 대기도 빠뜨리지 않는다")
        fun readInPages() {
            val newest = saveRequest("1001", requestedAt = now.plusSeconds(1))
            val sameTime = List(3) { saveRequest("200$it") }
            flushAndClear()

            val first = kakaoUnlinkRequestPersistenceAdapter.findOldest(after = null, limit = 2)
            val second = kakaoUnlinkRequestPersistenceAdapter.findOldest(after = first.last(), limit = 2)
            val third = kakaoUnlinkRequestPersistenceAdapter.findOldest(after = second.last(), limit = 2)

            assertEquals(sameTime.map { it.userId }.toSet(), (first + second.take(1)).map { it.userId }.toSet())
            assertEquals(newest.userId, second.last().userId)
            assertEquals(emptyList(), third)
        }
    }

    @Nested
    @DisplayName("deleteByKakaoMemberId()")
    inner class DeleteByKakaoMemberId {

        @Test
        @DisplayName("그 회원번호의 대기만 지우고, 같은 회원번호의 대기를 다시 저장할 수 있다")
        fun deleteOnlySameMemberId() {
            saveRequest("1001")
            val other = saveRequest("1002")
            flushAndClear()

            kakaoUnlinkRequestPersistenceAdapter.deleteByKakaoMemberId(ProviderUserId.of("1001"))
            kakaoUnlinkRequestPersistenceAdapter.deleteByKakaoMemberId(ProviderUserId.of("9999"))
            assertEquals(listOf(other.userId), findAllUserIds())

            val again = saveRequest("1001")
            flushAndClear()
            assertEquals(setOf(other.userId, again.userId), findAllUserIds().toSet())
        }
    }

    @Nested
    @DisplayName("동시 처리")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    inner class Concurrency {

        private val transaction by lazy { TransactionTemplate(transactionManager) }

        @Test
        @DisplayName("다른 트랜잭션이 잡은 대기는 기다리지 않고 건너뛰고, 잡지 않은 대기는 처리한다")
        fun skipLockedRequest() {
            withRequests("1001", "1002") { (locked, free) ->
                transaction.executeWithoutResult {
                    assertNotNull(kakaoUnlinkRequestPersistenceAdapter.findByUserIdForUpdateSkipLocked(locked.userId))

                    assertNull(inOtherTransaction { kakaoUnlinkRequestPersistenceAdapter.findByUserIdForUpdateSkipLocked(locked.userId) })
                    assertNotNull(inOtherTransaction { kakaoUnlinkRequestPersistenceAdapter.findByUserIdForUpdateSkipLocked(free.userId) })
                }
            }
        }

        @Test
        @DisplayName("처리 중인 대기를 회원번호로 지우면 처리가 끝날 때까지 기다리고, 둘 다 실패하지 않는다")
        fun waitForLockedRequest() {
            withRequests("1001") { (request) ->
                val deleting = CountDownLatch(1)
                Executors.newSingleThreadExecutor().use { executor ->
                    val waiting = transaction.execute {
                        assertNotNull(kakaoUnlinkRequestPersistenceAdapter.findByUserIdForUpdateSkipLocked(request.userId))
                        val delete = executor.submit {
                            transaction.executeWithoutResult {
                                deleting.countDown()
                                kakaoUnlinkRequestPersistenceAdapter.deleteByKakaoMemberId(request.kakaoMemberId)
                            }
                        }
                        assertTrue(deleting.await(10, TimeUnit.SECONDS))
                        assertFailsWith<TimeoutException> { delete.get(1, TimeUnit.SECONDS) }

                        kakaoUnlinkRequestPersistenceAdapter.deleteByUserId(request.userId)
                        delete
                    }

                    assertNotNull(waiting).get(10, TimeUnit.SECONDS)
                }
                assertEquals(emptyList(), transaction.execute { findAllUserIds() })
            }
        }

        private fun <T> inOtherTransaction(action: () -> T): T? {
            return Executors.newSingleThreadExecutor().use { executor ->
                executor.submit(Callable { transaction.execute { action() } }).get(10, TimeUnit.SECONDS)
            }
        }

        private fun withRequests(vararg memberIds: String, test: (List<KakaoUnlinkRequest>) -> Unit) {
            val requests = assertNotNull(transaction.execute { memberIds.map { saveRequest(it) } })
            try {
                test(requests)
            } finally {
                transaction.executeWithoutResult {
                    requests.forEach {
                        kakaoUnlinkRequestPersistenceAdapter.deleteByUserId(it.userId)
                        withdrawnUserJpaRepository.deleteById(it.userId.value)
                    }
                }
            }
        }
    }

    private fun saveRequest(memberId: String, requestedAt: Instant = now): KakaoUnlinkRequest {
        val userId = UserId.newId()
        withdrawnUserPersistenceAdapter.save(WithdrawnUser.create(userId, requestedAt))
        return KakaoUnlinkRequest.create(userId, ProviderUserId.of(memberId), requestedAt)
            .also { kakaoUnlinkRequestPersistenceAdapter.save(it) }
    }

    private fun findAllUserIds(): List<UserId> {
        return kakaoUnlinkRequestPersistenceAdapter.findOldest(after = null, limit = 10).map { it.userId }
    }
}
