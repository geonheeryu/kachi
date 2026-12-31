package me.rgunny.kachi.user.adapter.outbound.persistence.auth

import jakarta.persistence.PersistenceException
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import me.rgunny.kachi.user.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.PasswordHash
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.CannotAcquireLockException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate

@DisplayName("AdminPersistenceAdapter 통합 테스트")
class AdminPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adminPersistenceAdapter: AdminPersistenceAdapter

    @Autowired
    private lateinit var adminJpaRepository: AdminJpaRepository

    @Autowired
    private lateinit var transactionManager: PlatformTransactionManager

    private val now = UserTestFixture.NOW

    @Test
    @DisplayName("관리자가 없으면 모든 조회가 null이다")
    fun empty() {
        assertNull(adminPersistenceAdapter.findId())
        assertNull(adminPersistenceAdapter.find())
        assertNull(adminPersistenceAdapter.findForUpdate())
    }

    @Test
    @DisplayName("거부 중인 관리자를 저장하고 그대로 읽는다")
    fun saveLocked() {
        val locked = (1..Admin.MAX_ATTEMPTS).fold(admin("kachi-ops")) { admin, _ -> admin.attempt(now) }

        adminPersistenceAdapter.save(locked)
        flushAndClear()

        assertEquals(locked.id, adminPersistenceAdapter.findId())
        val found = assertNotNull(adminPersistenceAdapter.findForUpdate())
        assertEquals(locked.id, found.id)
        assertEquals(locked.loginId, found.loginId)
        assertEquals(locked.passwordHash.value, found.passwordHash.value)
        assertEquals(Admin.MAX_ATTEMPTS, found.attemptCount)
        assertEquals(locked.lockedUntil, found.lockedUntil)
    }

    @Test
    @DisplayName("바꾼 로그인 정보와 오른 버전을 함께 저장한다")
    fun changeLogin() {
        val saved = admin("kachi-ops").attempt(now)
        adminPersistenceAdapter.save(saved)
        flushAndClear()

        adminPersistenceAdapter.save(saved.changeLogin(AdminLoginId.of("kachi-admin"), PasswordHash.of("{bcrypt}second")))
        flushAndClear()

        val found = assertNotNull(adminPersistenceAdapter.findForUpdate())
        assertEquals(saved.id, found.id)
        assertEquals("kachi-admin", found.loginId.value)
        assertEquals("{bcrypt}second", found.passwordHash.value)
        assertEquals(1, found.loginVersion)
        assertEquals(0, found.attemptCount)
    }

    @Test
    @DisplayName("로그인 아이디가 달라도 둘째 관리자는 저장할 수 없다")
    fun rejectSecond() {
        adminPersistenceAdapter.save(admin("kachi-ops"))
        flushAndClear()
        adminPersistenceAdapter.save(admin("kachi-admin"))

        assertFailsWith<PersistenceException> {
            flushAndClear()
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("동시에 만든 관리자 가운데 하나만 남는다")
    fun createConcurrently() {
        val transaction = TransactionTemplate(transactionManager)
        val barrier = CyclicBarrier(CREATORS)

        try {
            val failures = runConcurrently(CREATORS) { index ->
                transaction.executeWithoutResult {
                    assertNull(adminPersistenceAdapter.findId())
                    barrier.await(10, TimeUnit.SECONDS)
                    adminPersistenceAdapter.save(admin("kachi-$index"))
                }
            }

            // MySQL이 늦은 쪽을 거절하는 두 방식 (중복 키, deadlock)
            assertEquals(
                emptyList(),
                failures.filterNot { it is DataIntegrityViolationException || it is CannotAcquireLockException }
            )
            assertEquals(CREATORS - 1, failures.size)
            assertEquals(1, adminJpaRepository.count())
        } finally {
            adminJpaRepository.deleteAll()
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("동시에 온 시도가 모두 횟수에 들어간다")
    fun countConcurrentAttempts() {
        val transaction = TransactionTemplate(transactionManager)

        try {
            transaction.executeWithoutResult { adminPersistenceAdapter.save(admin("kachi-ops")) }

            val failures = runConcurrently(CONCURRENT_ATTEMPTS) {
                transaction.executeWithoutResult {
                    // lock을 잡기 전에 식별자를 읽어도 다른 트랜잭션이 커밋한 횟수를 받는지 확인
                    assertNotNull(adminPersistenceAdapter.findId())
                    adminPersistenceAdapter.save(assertNotNull(adminPersistenceAdapter.findForUpdate()).attempt(now))
                }
            }

            assertEquals(emptyList(), failures)
            val found = transaction.execute { adminPersistenceAdapter.findForUpdate() }
            assertEquals(CONCURRENT_ATTEMPTS, found?.attemptCount)
        } finally {
            adminJpaRepository.deleteAll()
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("다른 트랜잭션이 관리자의 lock을 잡고 있어도 기다리지 않고 조회한다")
    fun findWhileLocked() {
        val transaction = TransactionTemplate(transactionManager)
        val saved = admin("kachi-ops")

        try {
            transaction.executeWithoutResult { adminPersistenceAdapter.save(saved) }

            val found = transaction.execute {
                assertNotNull(adminPersistenceAdapter.findForUpdate())
                Executors.newSingleThreadExecutor().use { executor ->
                    executor.submit(Callable { adminPersistenceAdapter.find() }).get(10, TimeUnit.SECONDS)
                }
            }

            assertEquals(saved.id, found?.id)
        } finally {
            adminJpaRepository.deleteAll()
        }
    }

    private fun runConcurrently(count: Int, task: (Int) -> Unit): List<Throwable> {
        return Executors.newFixedThreadPool(count).use { executor ->
            executor.invokeAll(List(count) { index -> Callable { runCatching { task(index) }.exceptionOrNull() } })
                .mapNotNull { it.get() }
        }
    }

    private fun admin(loginId: String): Admin = Admin.create(AdminLoginId.of(loginId), PasswordHash.of("{bcrypt}first"))

    private companion object {
        const val CREATORS = 4

        /** 거부가 시작되는 10번보다 적은 시도 횟수. */
        const val CONCURRENT_ATTEMPTS = 8
    }
}
