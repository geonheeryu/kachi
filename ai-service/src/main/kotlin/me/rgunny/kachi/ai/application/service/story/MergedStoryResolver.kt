package me.rgunny.kachi.ai.application.service.story

import me.rgunny.kachi.ai.application.exception.StoryMergeCycleException
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.stereotype.Component

/**
 * story의 흡수 체인을 끝까지 따라가 지금 기사를 받는 story를 찾는 resolver.
 */
@Component
class MergedStoryResolver(
    private val aiStoryPersistencePort: AiStoryPersistencePort
) {

    /**
     * [storyId]의 기사를 지금 받는 story(사본이 없으면 null)를 찾는 함수.
     */
    suspend fun resolve(storyId: StoryId): AiStory? {
        var current = aiStoryPersistencePort.findByStoryId(storyId) ?: return null
        val visited = mutableSetOf(storyId)
        while (true) {
            val next = current.mergedInto ?: return current
            if (!visited.add(next)) {
                throw StoryMergeCycleException(next)
            }
            current = checkNotNull(aiStoryPersistencePort.findByStoryId(next)) {
                "흡수 체인의 story 상태가 없습니다: ${next.value}"
            }
        }
    }
}
