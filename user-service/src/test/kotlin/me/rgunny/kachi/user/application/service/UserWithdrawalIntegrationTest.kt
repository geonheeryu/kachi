package me.rgunny.kachi.user.application.service

import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.user.UserServiceApplicationTestContainersConfig
import me.rgunny.kachi.user.application.exception.ChannelBindingNotFoundException
import me.rgunny.kachi.user.application.exception.InactiveUserException
import me.rgunny.kachi.user.application.exception.SubscriptionNotFoundException
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensCommand
import me.rgunny.kachi.user.application.port.inbound.binding.model.IssueTelegramLinkCommand
import me.rgunny.kachi.user.application.port.inbound.binding.model.RegisterWebhookBindingCommand
import me.rgunny.kachi.user.application.port.inbound.internal.model.FindSubscriptionRecipientsQuery
import me.rgunny.kachi.user.application.port.inbound.internal.model.ResolveChannelBindingQuery
import me.rgunny.kachi.user.application.port.inbound.subscription.model.RegisterSubscriptionCommand
import me.rgunny.kachi.user.application.port.inbound.subscription.model.UpdateSubscriptionCommand
import me.rgunny.kachi.user.application.port.inbound.user.model.DeactivateUserCommand
import me.rgunny.kachi.user.application.port.outbound.binding.ChannelBindingPersistencePort
import me.rgunny.kachi.user.application.port.outbound.subscription.SubscriptionPersistencePort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.SubscriptionId
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserStatus
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Import(UserServiceApplicationTestContainersConfig::class)
@DisplayName("사용자 탈퇴 통합 테스트")
class UserWithdrawalIntegrationTest @Autowired constructor(
    private val userCommandService: UserCommandService,
    private val channelBindingCommandService: ChannelBindingCommandService,
    private val subscriptionCommandService: SubscriptionCommandService,
    private val tokenService: TokenService,
    private val activeKeywordQueryService: ActiveKeywordQueryService,
    private val recipientQueryService: SubscriptionRecipientQueryService,
    private val channelBindingResolveService: ChannelBindingResolveService,
    private val userPersistencePort: UserPersistencePort,
    private val subscriptionPersistencePort: SubscriptionPersistencePort,
    private val channelBindingPersistencePort: ChannelBindingPersistencePort,
) {

    @Test
    @DisplayName("탈퇴하면 그 사용자의 구독과 채널 주소만 지워져 수집 키워드와 수신자에서 빠진다")
    fun removeSubscriptionsAndBindings() {
        val keyword = uniqueKeyword()
        val withdrawn = userWithBinding()
        val staying = userWithBinding()
        subscribe(withdrawn, keyword)
        subscribe(staying, keyword)
        val onlyWithdrawn = uniqueKeyword()
        subscribe(withdrawn, onlyWithdrawn)

        userCommandService.deactivate(DeactivateUserCommand(withdrawn))

        assertEquals(UserStatus.DELETED, userPersistencePort.findById(withdrawn)?.status)
        assertEquals(emptyList(), subscriptionPersistencePort.findAllByUserId(withdrawn))
        assertEquals(emptyList(), channelBindingPersistencePort.findAllByUserId(withdrawn))
        assertEquals(listOf(staying), recipients(keyword))
        assertEquals(emptyList(), recipients(onlyWithdrawn))
        assertEquals(
            listOf(keyword),
            activeKeywordQueryService.listActiveKeywords().map { it.canonicalKey }.filter { it in setOf(keyword, onlyWithdrawn) },
        )
        assertFailsWith<ChannelBindingNotFoundException> { channelBindingResolveService.resolve(slackOf(withdrawn)) }
        assertEquals(slackAddress(), channelBindingResolveService.resolve(slackOf(staying)).address)
    }

    @Test
    @DisplayName("구독, 채널 연결, 로그인 명령이 탈퇴와 겹치면 탈퇴 전에 끝나거나 거부되고 구독과 주소가 남지 않는다")
    fun leaveNothingAfterConcurrentCommands() {
        Executors.newFixedThreadPool(CONCURRENT_COMMANDS).use { executor ->
            repeat(REPEATS) {
                val userId = userWithBinding()
                val subscriptionId = subscribe(userId, uniqueKeyword())

                val failures = listOf(
                    { userCommandService.deactivate(DeactivateUserCommand(userId)) },
                    { subscribe(userId, uniqueKeyword()) },
                    { disable(userId, subscriptionId) },
                    { bind(userId, SubscriptionChannel.DISCORD) },
                    { channelBindingCommandService.issue(IssueTelegramLinkCommand(userId)) },
                    { tokenService.issue(IssueAuthTokensCommand(userId)) },
                ).map { command -> CompletableFuture.supplyAsync({ runCatching { command() }.exceptionOrNull() }, executor) }
                    .mapNotNull { it.join() }

                assertEquals(emptyList(), failures.filterNot { it is InactiveUserException || it is SubscriptionNotFoundException })
                assertEquals(UserStatus.DELETED, userPersistencePort.findById(userId)?.status)
                assertEquals(emptyList(), subscriptionPersistencePort.findAllByUserId(userId))
                assertEquals(emptyList(), channelBindingPersistencePort.findAllByUserId(userId))
            }
        }
    }

    private fun userWithBinding(): UserId {
        val userId = userPersistencePort.save(
            User.register(
                email = Email.of("${UUID.randomUUID()}@kachi.com"),
                nickname = Nickname.of("rgunny"),
                authProvider = AuthProvider.GOOGLE,
                providerUserId = ProviderUserId.of("${UUID.randomUUID()}"),
                registeredAt = UserTestFixture.NOW,
            )
        ).id
        bind(userId, SubscriptionChannel.SLACK)

        return userId
    }

    private fun bind(userId: UserId, channel: SubscriptionChannel) {
        channelBindingCommandService.register(
            RegisterWebhookBindingCommand(userId, channel, UserTestFixture.address(channel).value)
        )
    }

    private fun subscribe(userId: UserId, keyword: String): SubscriptionId {
        return subscriptionCommandService.register(
            RegisterSubscriptionCommand(userId, keyword, setOf(SubscriptionChannel.SLACK))
        ).id
    }

    private fun disable(userId: UserId, subscriptionId: SubscriptionId) {
        subscriptionCommandService.update(UpdateSubscriptionCommand(subscriptionId, userId, enabled = false))
    }

    private fun recipients(keyword: String): List<UserId> {
        return recipientQueryService.findRecipients(
            FindSubscriptionRecipientsQuery(keywords = listOf(keyword), cursor = null, limit = 10)
        ).recipients.map { it.userId }
    }

    private fun slackOf(userId: UserId): ResolveChannelBindingQuery {
        return ResolveChannelBindingQuery(userId, SubscriptionChannel.SLACK)
    }

    private fun slackAddress(): String {
        return UserTestFixture.address(SubscriptionChannel.SLACK).value
    }

    private fun uniqueKeyword(): String {
        return "withdrawal ${UUID.randomUUID()}"
    }

    private companion object {
        const val REPEATS = 20
        const val CONCURRENT_COMMANDS = 6
    }
}
