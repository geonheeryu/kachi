package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.exception.ChannelBindingNotActiveException
import me.rgunny.kachi.user.application.exception.DuplicateSubscriptionException
import me.rgunny.kachi.user.application.exception.SubscriptionAccessDeniedException
import me.rgunny.kachi.user.application.exception.SubscriptionNotFoundException
import me.rgunny.kachi.user.application.port.inbound.subscription.DeleteSubscriptionUseCase
import me.rgunny.kachi.user.application.port.inbound.subscription.RegisterSubscriptionUseCase
import me.rgunny.kachi.user.application.port.inbound.subscription.UpdateSubscriptionUseCase
import me.rgunny.kachi.user.application.port.inbound.subscription.model.DeleteSubscriptionCommand
import me.rgunny.kachi.user.application.port.inbound.subscription.model.RegisterSubscriptionCommand
import me.rgunny.kachi.user.application.port.inbound.subscription.model.SubscriptionResult
import me.rgunny.kachi.user.application.port.inbound.subscription.model.UpdateSubscriptionCommand
import me.rgunny.kachi.user.application.port.outbound.binding.ChannelBindingPersistencePort
import me.rgunny.kachi.user.application.port.outbound.keyword.KeywordPersistencePort
import me.rgunny.kachi.user.application.port.outbound.subscription.SubscriptionPersistencePort
import me.rgunny.kachi.user.domain.CanonicalKey
import me.rgunny.kachi.user.domain.Keyword
import me.rgunny.kachi.user.domain.KeywordName
import me.rgunny.kachi.user.domain.Subscription
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.SubscriptionId
import me.rgunny.kachi.user.domain.UserId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

/**
 * 구독을 등록·수정·삭제하는 서비스.
 */
@Service
@Transactional
class SubscriptionCommandService(
    private val keywordPersistencePort: KeywordPersistencePort,
    private val subscriptionPersistencePort: SubscriptionPersistencePort,
    private val channelBindingPersistencePort: ChannelBindingPersistencePort,
    private val activeUserValidator: ActiveUserValidator,
    private val clock: Clock
) : RegisterSubscriptionUseCase, UpdateSubscriptionUseCase, DeleteSubscriptionUseCase {

    override fun register(command: RegisterSubscriptionCommand): SubscriptionResult {
        // 1. 활성 사용자만, 연결된 채널로만 구독할 수 있다.
        activeUserValidator.getForUpdate(command.userId)
        requireActiveBindings(command.userId, command.channels)

        val displayName = KeywordName.of(command.name)
        val now = Instant.now(clock)
        // 2. 표기가 달라도 정규화 값이 같으면 같은 키워드다.
        val keyword = findOrCreateKeyword(displayName, now)

        // 3. 중복은 canonical 키워드 id로 판정한다.
        if (subscriptionPersistencePort.existsByUserIdAndKeywordId(command.userId, keyword.id)) {
            throw DuplicateSubscriptionException(command.userId, keyword.displayName)
        }

        val subscription = Subscription.create(
            userId = command.userId,
            keywordId = keyword.id,
            channels = command.channels,
            registeredAt = now
        )

        return SubscriptionResult.of(subscriptionPersistencePort.save(subscription), keyword)
    }

    /**
     * 구독의 채널과 활성 여부를 각각 바꾸는 함수.
     */
    override fun update(command: UpdateSubscriptionCommand): SubscriptionResult {
        val subscription = getOwnedForUpdate(command.subscriptionId, command.userId)

        var updated = subscription

        if (command.channels != null) {
            requireActiveBindings(subscription.userId, command.channels)
            updated = updated.changeChannels(command.channels)
        }

        if (command.enabled != null) {
            updated = if (command.enabled) {
                updated.enable()
            } else {
                updated.disable(Instant.now(clock))
            }
        }

        val keyword = requireNotNull(keywordPersistencePort.findById(subscription.keywordId)) {
            "구독이 참조하는 키워드가 없습니다: ${subscription.keywordId.value}"
        }

        return SubscriptionResult.of(subscriptionPersistencePort.save(updated), keyword)
    }

    override fun delete(command: DeleteSubscriptionCommand) {
        val subscription = getOwnedForUpdate(command.subscriptionId, command.userId)

        subscriptionPersistencePort.deleteById(subscription.id)
    }

    /**
     * 사용자가 소유한 구독을 바꾸려고 읽는 함수.
     *
     * 구독보다 사용자를 먼저 잠가야 겹친 요청이 지운 구독을 옛 값으로 읽지 않는다.
     */
    private fun getOwnedForUpdate(subscriptionId: SubscriptionId, userId: UserId): Subscription {
        activeUserValidator.getForUpdate(userId)

        val subscription = subscriptionPersistencePort.findById(subscriptionId)
            ?: throw SubscriptionNotFoundException(subscriptionId)

        if (subscription.userId != userId) {
            throw SubscriptionAccessDeniedException(subscriptionId, userId)
        }

        return subscription
    }

    private fun requireActiveBindings(userId: UserId, channels: Set<SubscriptionChannel>) {
        channels.sorted().forEach { channel ->
            val binding = channelBindingPersistencePort.findByUserIdAndChannel(userId, channel)

            if (binding == null || !binding.isActive) {
                throw ChannelBindingNotActiveException(userId, channel)
            }
        }
    }

    private fun findOrCreateKeyword(displayName: KeywordName, now: Instant): Keyword {
        val canonicalKey = CanonicalKey.of(displayName.value)

        return keywordPersistencePort.findByCanonicalKey(canonicalKey)
            ?: keywordPersistencePort.save(Keyword.create(displayName = displayName, createdAt = now))
    }
}
