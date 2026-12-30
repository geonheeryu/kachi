package me.rgunny.kachi.user.application.service

import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import me.rgunny.kachi.user.UserServiceApplicationTestContainersConfig
import me.rgunny.kachi.user.application.exception.SubscriptionNotFoundException
import me.rgunny.kachi.user.application.port.inbound.binding.model.RegisterWebhookBindingCommand
import me.rgunny.kachi.user.application.port.inbound.subscription.model.DeleteSubscriptionCommand
import me.rgunny.kachi.user.application.port.inbound.subscription.model.RegisterSubscriptionCommand
import me.rgunny.kachi.user.application.port.inbound.subscription.model.UpdateSubscriptionCommand
import me.rgunny.kachi.user.application.port.outbound.subscription.SubscriptionPersistencePort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.Email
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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Import(UserServiceApplicationTestContainersConfig::class)
@DisplayName("구독의 겹친 요청 통합 테스트")
class SubscriptionConcurrencyIntegrationTest @Autowired constructor(
    private val channelBindingCommandService: ChannelBindingCommandService,
    private val subscriptionCommandService: SubscriptionCommandService,
    private val userPersistencePort: UserPersistencePort,
    private val subscriptionPersistencePort: SubscriptionPersistencePort,
) {

    @Test
    @DisplayName("같은 구독의 삭제와 수정이 겹치면 늦은 요청은 구독이 없다고 답하고 구독이 남지 않는다")
    fun deleteAndUpdateConcurrently() {
        Executors.newFixedThreadPool(CONCURRENT_COMMANDS).use { executor ->
            repeat(REPEATS) {
                val userId = userWithBindings()
                val subscriptionId = subscriptionCommandService.register(
                    RegisterSubscriptionCommand(userId, "concurrency ${UUID.randomUUID()}", setOf(SubscriptionChannel.SLACK))
                ).id

                val failures = listOf(
                    { subscriptionCommandService.delete(DeleteSubscriptionCommand(subscriptionId, userId)) },
                    { subscriptionCommandService.delete(DeleteSubscriptionCommand(subscriptionId, userId)) },
                    { update(UpdateSubscriptionCommand(subscriptionId, userId, enabled = false)) },
                    { update(UpdateSubscriptionCommand(subscriptionId, userId, channels = setOf(SubscriptionChannel.DISCORD))) },
                ).map { command -> CompletableFuture.supplyAsync({ runCatching { command() }.exceptionOrNull() }, executor) }
                    .mapNotNull { it.join() }

                assertEquals(emptyList(), failures.filterNot { it is SubscriptionNotFoundException })
                assertEquals(emptyList(), subscriptionPersistencePort.findAllByUserId(userId))
            }
        }
    }

    private fun update(command: UpdateSubscriptionCommand) {
        subscriptionCommandService.update(command)
    }

    private fun userWithBindings(): UserId {
        val userId = userPersistencePort.save(
            User.register(
                email = Email.of("${UUID.randomUUID()}@kachi.com"),
                nickname = Nickname.of("rgunny"),
                authProvider = AuthProvider.GOOGLE,
                providerUserId = ProviderUserId.of("${UUID.randomUUID()}"),
                registeredAt = UserTestFixture.NOW,
            )
        ).id
        listOf(SubscriptionChannel.SLACK, SubscriptionChannel.DISCORD).forEach { channel ->
            channelBindingCommandService.register(
                RegisterWebhookBindingCommand(userId, channel, UserTestFixture.address(channel).value)
            )
        }

        return userId
    }

    private companion object {
        const val REPEATS = 20
        const val CONCURRENT_COMMANDS = 4
    }
}
