package me.rgunny.kachi.ai.fake

import java.util.concurrent.atomic.AtomicInteger
import me.rgunny.kachi.ai.application.port.inbound.summary.SummarizeDueStoryUseCase
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import me.rgunny.kachi.ai.application.port.inbound.summary.model.SummarizeDueStoryResult
import me.rgunny.kachi.ai.fixture.AiTestFixture

/**
 * 몇 번째 호출인지(1부터) 받는 [reply]의 결과로 답하고, 호출 수와 동시에 진행한 호출의 최댓값을 세는 fake.
 */
class ScriptedSummarizeDueStoryUseCase(
    private val reply: suspend (Int) -> StorySummaryOutcome?
) : SummarizeDueStoryUseCase {

    private val calls = AtomicInteger()
    private val active = AtomicInteger()
    private val peak = AtomicInteger()

    val callCount: Int
        get() = calls.get()

    val maxActive: Int
        get() = peak.get()

    override suspend fun summarizeNext(): SummarizeDueStoryResult? {
        peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)

        return try {
            reply(calls.incrementAndGet())?.let { SummarizeDueStoryResult(storyId = AiTestFixture.STORY_ID, outcome = it) }
        } finally {
            active.decrementAndGet()
        }
    }
}
