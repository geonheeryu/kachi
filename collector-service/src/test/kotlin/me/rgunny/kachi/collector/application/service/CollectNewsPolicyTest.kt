package me.rgunny.kachi.collector.application.service

import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [CollectNewsPolicy]의 나이 상한 판정과 생성 검증 단위 테스트.
 */
@DisplayName("CollectNewsPolicy")
class CollectNewsPolicyTest {
    private val collectedAt = CollectorTestFixture.NOW
    private val policy = CollectNewsPolicy(maxAge = Duration.ofHours(48))

    @Test
    @DisplayName("발행 뒤 정확히 maxAge가 지난 기사는 받는다")
    fun acceptArticleExactlyAtMaxAge() {
        assertTrue(policy.accepts(publishedAt = collectedAt.minus(Duration.ofHours(48)), collectedAt = collectedAt))
    }

    @Test
    @DisplayName("발행 뒤 maxAge에서 1초를 넘긴 기사는 받지 않는다")
    fun rejectArticleOneSecondOverMaxAge() {
        val publishedAt = collectedAt.minus(Duration.ofHours(48)).minusSeconds(1)

        assertFalse(policy.accepts(publishedAt = publishedAt, collectedAt = collectedAt))
    }

    @Test
    @DisplayName("발행 시각이 수집 시각보다 49시간 뒤인 기사도 받는다")
    fun acceptArticlePublishedAfterCollectedAt() {
        assertTrue(policy.accepts(publishedAt = collectedAt.plus(Duration.ofHours(49)), collectedAt = collectedAt))
    }

    @Test
    @DisplayName("maxAge가 0이면 생성에 실패한다")
    fun rejectZeroMaxAge() {
        assertFailsWith<IllegalArgumentException> { CollectNewsPolicy(maxAge = Duration.ZERO) }
    }

    @Test
    @DisplayName("maxAge가 음수면 생성에 실패한다")
    fun rejectNegativeMaxAge() {
        assertFailsWith<IllegalArgumentException> { CollectNewsPolicy(maxAge = Duration.ofSeconds(-1)) }
    }

    @Test
    @DisplayName("maxAge가 양수면 그 값으로 생성된다")
    fun createWithPositiveMaxAge() {
        assertEquals(Duration.ofSeconds(1), CollectNewsPolicy(maxAge = Duration.ofSeconds(1)).maxAge)
    }
}
