package me.rgunny.kachi.story.application.port.outbound.story

import me.rgunny.kachi.story.application.port.outbound.story.model.AttachOutcome
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryArticle
import me.rgunny.kachi.story.domain.outbox.StoryOutbox

/**
 * 기사 한 건을 story에 붙인 결과를 한 트랜잭션에 쓰는 출력 포트.
 */
interface StoryAssemblyPersistencePort {

    /** 새 story를 첫 기사와 함께 만드는 함수(같은 기사가 이미 있으면 [AttachOutcome.DUPLICATED]). */
    suspend fun openStory(story: Story, article: StoryArticle, outbox: StoryOutbox): AttachOutcome

    /**
     * 있는 story에 기사를 붙이는 함수(그사이 story가 바뀌었으면 [AttachOutcome.STORY_CHANGED], 같은 기사가 이미 있으면 [AttachOutcome.DUPLICATED]).
     */
    suspend fun attach(article: StoryArticle, story: Story, expectedVersion: Long, outbox: StoryOutbox): AttachOutcome
}
