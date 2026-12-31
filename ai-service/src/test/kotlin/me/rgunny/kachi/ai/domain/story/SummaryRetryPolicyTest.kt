package me.rgunny.kachi.ai.domain.story

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("SummaryRetryPolicy")
class SummaryRetryPolicyTest {

    @Test
    @DisplayName("연속으로 미룰 때마다 간격이 두 배로 늘고 상한에서 멈춘다")
    fun doubleUntilMax() {
        val policy = SummaryRetryPolicy(baseDelay = Duration.ofMinutes(1), maxDelay = Duration.ofMinutes(10))

        assertEquals(
            listOf(1L, 2L, 4L, 8L, 10L, 10L),
            (0..5).map { policy.delayAfter(it).toMinutes() }
        )
        assertEquals(Duration.ofMinutes(10), policy.delayAfter(Int.MAX_VALUE))
    }

    @Test
    @DisplayName("첫 간격이 0이거나 상한보다 길면 만들 수 없다")
    fun rejectInvalidDelay() {
        assertFailsWith<IllegalArgumentException> { SummaryRetryPolicy(Duration.ZERO, Duration.ofMinutes(1)) }
        assertFailsWith<IllegalArgumentException> { SummaryRetryPolicy(Duration.ofMinutes(2), Duration.ofMinutes(1)) }
    }
}
