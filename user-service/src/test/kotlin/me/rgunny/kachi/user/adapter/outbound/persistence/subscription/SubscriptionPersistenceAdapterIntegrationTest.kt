package me.rgunny.kachi.user.adapter.outbound.persistence.subscription

import jakarta.persistence.PersistenceException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.user.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.user.adapter.outbound.persistence.keyword.KeywordPersistenceAdapter
import me.rgunny.kachi.user.application.service.UserIdByteOrder
import me.rgunny.kachi.user.domain.Keyword
import me.rgunny.kachi.user.domain.KeywordName
import me.rgunny.kachi.user.domain.Subscription
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.SubscriptionId
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

@DisplayName("SubscriptionPersistenceAdapter 통합 테스트")
class SubscriptionPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var keywordPersistenceAdapter: KeywordPersistenceAdapter

    @Autowired
    private lateinit var subscriptionPersistenceAdapter: SubscriptionPersistenceAdapter

    private val now = UserTestFixture.NOW
    private lateinit var keyword: Keyword

    @BeforeEach
    fun setUp() {
        keyword = keywordPersistenceAdapter.save(Keyword.create(KeywordName.of("Tesla"), now))
    }

    @Nested
    @DisplayName("save()")
    inner class Save {

        @Test
        @DisplayName("채널 집합까지 저장하고 복원한다")
        fun saveWithChannels() {
            val channels = setOf(SubscriptionChannel.SLACK, SubscriptionChannel.TELEGRAM)
            val saved = subscriptionPersistenceAdapter.save(subscription(UserId.newId(), channels))
            flushAndClear()

            val found = subscriptionPersistenceAdapter.findById(saved.id)

            assertNotNull(found)
            assertEquals(channels, found.channels)
            assertEquals(keyword.id, found.keywordId)
            assertTrue(found.enabled)
        }

        @Test
        @DisplayName("채널을 바꿔 다시 저장하면 컬렉션이 교체된다")
        fun replaceChannels() {
            val saved = subscriptionPersistenceAdapter.save(subscription(UserId.newId(), setOf(SubscriptionChannel.SLACK)))
            flushAndClear()

            subscriptionPersistenceAdapter.save(saved.changeChannels(setOf(SubscriptionChannel.DISCORD)))
            flushAndClear()

            assertEquals(setOf(SubscriptionChannel.DISCORD), subscriptionPersistenceAdapter.findById(saved.id)?.channels)
        }

        @Test
        @DisplayName("같은 사용자는 같은 키워드를 두 번 구독할 수 없다")
        fun rejectDuplicateUserKeyword() {
            val userId = UserId.newId()
            subscriptionPersistenceAdapter.save(subscription(userId, setOf(SubscriptionChannel.SLACK)))
            subscriptionPersistenceAdapter.save(subscription(userId, setOf(SubscriptionChannel.SLACK)))

            assertFailsWith<PersistenceException> {
                flushAndClear()
            }
        }
    }

    @Nested
    @DisplayName("deleteById()")
    inner class DeleteById {

        @Test
        @DisplayName("그 구독과 채널 행만 지우고 키워드와 다른 구독은 남긴다")
        fun deleteOnlyGivenSubscription() {
            val userId = UserId.newId()
            val channels = setOf(SubscriptionChannel.SLACK, SubscriptionChannel.TELEGRAM)
            val deleted = subscriptionPersistenceAdapter.save(subscription(userId, channels))
            val other = subscriptionPersistenceAdapter.save(subscription(UserId.newId(), channels))
            flushAndClear()

            subscriptionPersistenceAdapter.deleteById(deleted.id)
            flushAndClear()

            assertNull(subscriptionPersistenceAdapter.findById(deleted.id))
            assertEquals(0L, countChannelRows(deleted.id))
            assertEquals(channels, subscriptionPersistenceAdapter.findById(other.id)?.channels)
            assertEquals(keyword.id, keywordPersistenceAdapter.findById(keyword.id)?.id)
        }

        @Test
        @DisplayName("이미 없는 구독을 지워도 오류가 나지 않는다")
        fun ignoreMissingSubscription() {
            subscriptionPersistenceAdapter.deleteById(SubscriptionId.newId())
        }
    }

    @Nested
    @DisplayName("deleteAllByUserId()")
    inner class DeleteAllByUserId {

        @Test
        @DisplayName("그 사용자의 구독과 채널 행만 지운다")
        fun deleteOnlyUserSubscriptions() {
            val withdrawn = UserId.newId()
            val staying = UserId.newId()
            val channels = setOf(SubscriptionChannel.SLACK, SubscriptionChannel.TELEGRAM)
            val deleted = subscriptionPersistenceAdapter.save(subscription(withdrawn, channels))
            subscriptionPersistenceAdapter.save(subscription(staying, channels))
            flushAndClear()
            assertEquals(2L, countChannelRows(deleted.id))

            subscriptionPersistenceAdapter.deleteAllByUserId(withdrawn)
            flushAndClear()

            assertEquals(emptyList(), subscriptionPersistenceAdapter.findAllByUserId(withdrawn))
            assertEquals(0L, countChannelRows(deleted.id))
            assertEquals(listOf(channels), subscriptionPersistenceAdapter.findAllByUserId(staying).map { it.channels })
        }
    }

    @Nested
    @DisplayName("조회")
    inner class Find {

        @Test
        @DisplayName("사용자 ID로 구독 목록을 조회하고 존재 여부를 확인한다")
        fun findAllByUserIdAndExists() {
            val userId = UserId.newId()
            val other = keywordPersistenceAdapter.save(Keyword.create(KeywordName.of("NVIDIA"), now))
            subscriptionPersistenceAdapter.save(subscription(userId, setOf(SubscriptionChannel.SLACK)))
            subscriptionPersistenceAdapter.save(
                Subscription.create(userId, other.id, setOf(SubscriptionChannel.SLACK), now)
            )
            subscriptionPersistenceAdapter.save(subscription(UserId.newId(), setOf(SubscriptionChannel.SLACK)))
            flushAndClear()

            val subscriptions = subscriptionPersistenceAdapter.findAllByUserId(userId)

            assertEquals(setOf(keyword.id, other.id), subscriptions.map { it.keywordId }.toSet())
            assertTrue(subscriptionPersistenceAdapter.existsByUserIdAndKeywordId(userId, keyword.id))
            assertEquals(false, subscriptionPersistenceAdapter.existsByUserIdAndKeywordId(UserId.newId(), keyword.id))
        }
    }

    @Nested
    @DisplayName("수신자 페이지 조회")
    inner class RecipientPage {
        private val zero = userId("00000000-0000-7000-8000-000000000000")
        private val signedMax = userId("7fffffff-ffff-7fff-bfff-ffffffffffff")
        private val signedMin = userId("80000000-0000-7000-8000-000000000000")
        private val allOnes = userId("ffffffff-ffff-7fff-bfff-ffffffffffff")

        @Test
        @DisplayName("키워드의 enabled 구독 사용자만 user_id 바이트 순으로 읽고 병합 Comparator도 같은 순서를 낸다")
        fun findEnabledUserIdsInByteOrder() {
            val other = keywordPersistenceAdapter.save(Keyword.create(KeywordName.of("NVIDIA"), now))
            saveSubscribers(listOf(allOnes, signedMin, zero, signedMax))
            subscriptionPersistenceAdapter.save(subscription(UserId.newId(), setOf(SubscriptionChannel.SLACK)).disable(now))
            subscriptionPersistenceAdapter.save(Subscription.create(UserId.newId(), other.id, setOf(SubscriptionChannel.SLACK), now))
            flushAndClear()

            val userIds = subscriptionPersistenceAdapter.findEnabledUserIdsByKeywordId(keyword.id, cursor = null, limit = 10)

            assertEquals(listOf(zero, signedMax, signedMin, allOnes), userIds)
            assertEquals(userIds, userIds.shuffled().sortedWith(UserIdByteOrder))
        }

        @Test
        @DisplayName("커서 다음부터 limit명만 읽는다")
        fun findEnabledUserIdsAfterCursor() {
            saveSubscribers(listOf(allOnes, signedMin, zero, signedMax))
            flushAndClear()

            val userIds = subscriptionPersistenceAdapter.findEnabledUserIdsByKeywordId(keyword.id, cursor = signedMax, limit = 1)

            assertEquals(listOf(signedMin), userIds)
        }

        @Test
        @DisplayName("키워드 여럿 x 사용자 여럿의 enabled 구독을 채널까지 읽는다")
        fun findAllEnabledByKeywordIdsAndUserIds() {
            val other = keywordPersistenceAdapter.save(Keyword.create(KeywordName.of("NVIDIA"), now))
            val unrelated = keywordPersistenceAdapter.save(Keyword.create(KeywordName.of("TSMC"), now))
            val channels = setOf(SubscriptionChannel.SLACK, SubscriptionChannel.DISCORD)
            subscriptionPersistenceAdapter.save(subscription(zero, channels))
            subscriptionPersistenceAdapter.save(Subscription.create(zero, other.id, setOf(SubscriptionChannel.TELEGRAM), now))
            subscriptionPersistenceAdapter.save(Subscription.create(zero, unrelated.id, setOf(SubscriptionChannel.SLACK), now))
            subscriptionPersistenceAdapter.save(Subscription.create(signedMin, other.id, setOf(SubscriptionChannel.SLACK), now).disable(now))
            subscriptionPersistenceAdapter.save(subscription(allOnes, channels))
            flushAndClear()

            val subscriptions = subscriptionPersistenceAdapter.findAllEnabledByKeywordIdsAndUserIds(
                keywordIds = setOf(keyword.id, other.id),
                userIds = setOf(zero, signedMin)
            )

            assertEquals(
                setOf(Triple(zero, keyword.id, channels), Triple(zero, other.id, setOf(SubscriptionChannel.TELEGRAM))),
                subscriptions.map { Triple(it.userId, it.keywordId, it.channels) }.toSet()
            )
            assertEquals(2, subscriptions.size)
        }

        private fun saveSubscribers(userIds: List<UserId>) {
            userIds.forEach { subscriptionPersistenceAdapter.save(subscription(it, setOf(SubscriptionChannel.SLACK))) }
        }

        private fun userId(value: String): UserId = UserId.of(UUID.fromString(value))
    }

    private fun countChannelRows(subscriptionId: SubscriptionId): Any {
        return entityManager.createNativeQuery("select count(*) from subscription_channels where subscription_id = :id")
            .setParameter("id", subscriptionId.value)
            .singleResult
    }

    private fun subscription(userId: UserId, channels: Set<SubscriptionChannel>): Subscription {
        return Subscription.create(
            userId = userId,
            keywordId = keyword.id,
            channels = channels,
            registeredAt = now
        )
    }
}
