package me.rgunny.kachi.user.application.service

import jakarta.persistence.EntityManager
import java.sql.DriverManager
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail
import me.rgunny.kachi.user.UserServiceApplicationTestContainersConfig
import me.rgunny.kachi.user.application.exception.LinkTokenInvalidException
import me.rgunny.kachi.user.application.port.inbound.binding.model.CompleteTelegramLinkCommand
import me.rgunny.kachi.user.application.port.inbound.binding.model.IssueTelegramLinkCommand
import me.rgunny.kachi.user.application.port.inbound.binding.model.RevokeChannelBindingCommand
import me.rgunny.kachi.user.application.port.inbound.user.model.DeactivateUserCommand
import me.rgunny.kachi.user.application.port.outbound.binding.ChannelBindingPersistencePort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.ChannelBinding
import me.rgunny.kachi.user.domain.ChannelBindingStatus
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.LinkTokenHash
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.mysql.MySQLContainer

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Import(UserServiceApplicationTestContainersConfig::class)
@DisplayName("채널 연결 완료와 겹친 요청 통합 테스트")
class ChannelBindingConcurrencyIntegrationTest @Autowired constructor(
    private val channelBindingCommandService: ChannelBindingCommandService,
    private val userCommandService: UserCommandService,
    private val userPersistencePort: UserPersistencePort,
    private val channelBindingPersistencePort: ChannelBindingPersistencePort,
    private val entityManager: EntityManager,
    private val mysqlContainer: MySQLContainer,
    transactionManager: PlatformTransactionManager,
) {
    private val transaction = TransactionTemplate(transactionManager)

    @Test
    @DisplayName("해지가 먼저 끝나면 연결 완료는 거부되고 해지된 채로 남는다")
    fun completeAfterConcurrentRevoke() {
        val userId = user()
        val token = issueToken(userId)

        val failure = completeDuring(token) {
            channelBindingCommandService.revoke(RevokeChannelBindingCommand(userId, SubscriptionChannel.TELEGRAM))
        }

        assertIs<LinkTokenInvalidException>(failure)
        val binding = assertNotNull(telegramOf(userId))
        assertEquals(ChannelBindingStatus.REVOKED, binding.status)
        assertNull(binding.address)
    }

    @Test
    @DisplayName("재발급이 먼저 끝나면 이전 토큰의 연결 완료는 거부되고 새 토큰이 남는다")
    fun completeAfterConcurrentIssue() {
        val userId = user()
        val token = issueToken(userId)
        lateinit var reissued: String

        val failure = completeDuring(token) { reissued = issueToken(userId) }

        assertIs<LinkTokenInvalidException>(failure)
        val binding = assertNotNull(telegramOf(userId))
        assertEquals(ChannelBindingStatus.PENDING, binding.status)
        assertEquals(LinkTokenHash.of(reissued), binding.linkTokenHash)
    }

    @Test
    @DisplayName("탈퇴가 먼저 끝나면 연결 완료는 거부되고 바인딩이 남지 않는다")
    fun completeAfterConcurrentDeactivate() {
        val userId = user()
        val token = issueToken(userId)

        val failure = completeDuring(token) { userCommandService.deactivate(DeactivateUserCommand(userId)) }

        assertIs<LinkTokenInvalidException>(failure)
        assertNull(telegramOf(userId))
    }

    /** [first]가 커밋하기 전에 연결 완료를 시작해 행 lock을 기다리게 하고, 연결 완료가 낸 예외를 돌려주는 함수. */
    private fun completeDuring(token: String, first: () -> Unit): Throwable? {
        return Executors.newSingleThreadExecutor().use { executor ->
            val completion = assertNotNull(
                transaction.execute {
                    first()
                    entityManager.flush()

                    CompletableFuture.supplyAsync({ complete(token) }, executor)
                        .also { awaitLockOrEnd(it) }
                }
            )

            completion.join()
        }
    }

    private fun complete(token: String): Throwable? {
        return runCatching {
            channelBindingCommandService.complete(CompleteTelegramLinkCommand(token, CHAT_ID))
        }.exceptionOrNull()
    }

    private fun awaitLockOrEnd(completion: CompletableFuture<*>) {
        repeat(LOCK_CHECKS) {
            if (isWaitingForLock()) {
                return
            }
            try {
                completion.get(LOCK_CHECK_INTERVAL_MILLIS, TimeUnit.MILLISECONDS)
                return
            } catch (_: TimeoutException) {
                // 연결 완료가 아직 lock에 닿지 않음
            }
        }
        fail("연결 완료가 lock을 기다리지도 끝나지도 않음")
    }

    private fun isWaitingForLock(): Boolean {
        return DriverManager.getConnection(mysqlContainer.jdbcUrl, "root", mysqlContainer.password).use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(LOCK_WAITS).use { it.next() && it.getInt(1) > 0 }
            }
        }
    }

    private fun issueToken(userId: UserId): String {
        return channelBindingCommandService.issue(IssueTelegramLinkCommand(userId)).linkUrl.substringAfter("?start=")
    }

    private fun telegramOf(userId: UserId): ChannelBinding? {
        return channelBindingPersistencePort.findByUserIdAndChannel(userId, SubscriptionChannel.TELEGRAM)
    }

    private fun user(): UserId {
        return userPersistencePort.save(
            User.register(
                email = Email.of("${UUID.randomUUID()}@kachi.com"),
                nickname = Nickname.of("rgunny"),
                authProvider = AuthProvider.GOOGLE,
                providerUserId = ProviderUserId.of("${UUID.randomUUID()}"),
                registeredAt = UserTestFixture.NOW,
            )
        ).id
    }

    private companion object {
        const val CHAT_ID = "987654321"

        const val LOCK_CHECKS = 200
        const val LOCK_CHECK_INTERVAL_MILLIS = 50L

        // root로만 읽을 수 있는 표
        const val LOCK_WAITS = "select count(*) from performance_schema.data_lock_waits"
    }
}
