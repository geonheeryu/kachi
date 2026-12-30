package me.rgunny.kachi.ai.domain.story

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("SummarySchedulePolicy")
class SummarySchedulePolicyTest {

    private val now = AiTestFixture.NOW
    private val policy = AiTestFixture.SCHEDULE

    @Test
    @DisplayName("미요약 기사가 없으면 요약할 시각이 없다")
    fun noDueWithoutPending() {
        assertNull(policy.dueAt(pendingCount = 0, oldestPendingAt = null, latestVersionAt = now, now = now))
    }

    @Test
    @DisplayName("버전이 없는 story는 기사가 모이면 바로, 모자라면 첫 기사 뒤 10분에 요약한다")
    fun dueOfFirstVersion() {
        val oldest = now.minus(Duration.ofMinutes(4))

        assertEquals(now, policy.dueAt(3, oldest, latestVersionAt = null, now = now))
        assertEquals(oldest.plus(Duration.ofMinutes(10)), policy.dueAt(2, oldest, latestVersionAt = null, now = now))
    }

    @Test
    @DisplayName("버전이 있는 story는 기사가 모이면 마지막 버전 뒤 30분, 모자라면 60분에 요약한다")
    fun dueOfNextVersion() {
        val latest = now.minus(Duration.ofMinutes(5))

        assertEquals(latest.plus(Duration.ofMinutes(30)), policy.dueAt(3, now, latestVersionAt = latest, now = now))
        assertEquals(latest.plus(Duration.ofMinutes(60)), policy.dueAt(1, now, latestVersionAt = latest, now = now))
    }

    @Test
    @DisplayName("0 이하의 값과 대기 상한보다 긴 최소 간격은 거부한다")
    fun rejectInvalidValues() {
        assertFailsWith<IllegalArgumentException> { policy.copy(minNewArticles = 0) }
        assertFailsWith<IllegalArgumentException> { policy.copy(minInterval = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> { policy.copy(firstMaxWait = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> { policy.copy(minInterval = Duration.ofMinutes(61)) }
    }
}
