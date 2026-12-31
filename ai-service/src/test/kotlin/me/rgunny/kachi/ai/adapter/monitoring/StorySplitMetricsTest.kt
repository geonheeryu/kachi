package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlin.test.assertEquals
import me.rgunny.kachi.ai.domain.story.SplitRejectionReason
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StorySplitMetrics")
class StorySplitMetricsTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = StorySplitMetrics(registry)

    private fun counts(): Map<String, Double> {
        return registry.get(AiMetricContract.STORY_SPLIT_RESOLVED).counters()
            .associate { "${it.id.getTag("outcome")}/${it.id.getTag("reason")}" to it.count() }
    }

    @Test
    @DisplayName("기록하기 전에도 받아들임 하나와 거절 사유 전부가 0으로 있다")
    fun registerCountersAtZero() {
        val expected = SplitRejectionReason.entries.map { "rejected/${it.name}" } + "accepted/NONE"

        assertEquals(expected.associateWith { 0.0 }, counts())
    }

    @Test
    @DisplayName("받아들인 요청은 답한 수만큼, 거절은 사유마다 센다")
    fun countResolved() {
        metrics.recordAccepted(requestCount = 2)
        metrics.recordRejected(SplitRejectionReason.TOO_SIMILAR)

        assertEquals(mapOf("accepted/NONE" to 2.0, "rejected/TOO_SIMILAR" to 1.0), counts().filterValues { it > 0 })
    }
}
