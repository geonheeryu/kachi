package me.rgunny.kachi.ai.application.service.quarantine

import me.rgunny.kachi.ai.application.port.inbound.quarantine.FindStoryQuarantinesUseCase
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantinesQuery
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantinesResult
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.StoryQuarantineSnapshot
import me.rgunny.kachi.ai.application.port.outbound.quarantine.StoryQuarantinePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.quarantine.model.StoryQuarantineCursor
import org.springframework.stereotype.Service

/**
 * story 격리 기록을 최근에 격리한 순으로 나눠 읽는 조회 유스케이스.
 */
@Service
class FindStoryQuarantinesService(
    private val storyQuarantinePersistencePort: StoryQuarantinePersistencePort
) : FindStoryQuarantinesUseCase {

    override suspend fun find(query: FindStoryQuarantinesQuery): FindStoryQuarantinesResult {
        // 다음 페이지가 있는지 알려고 하나 더 읽음
        val found = storyQuarantinePersistencePort.findPage(query.status, query.after, query.size + 1)
        val page = found.take(query.size)

        return FindStoryQuarantinesResult(
            quarantines = page.map(StoryQuarantineSnapshot::from),
            next = page.lastOrNull()
                ?.takeIf { found.size > query.size }
                ?.let { StoryQuarantineCursor(quarantinedAt = it.quarantinedAt, quarantineId = it.id) }
        )
    }
}
