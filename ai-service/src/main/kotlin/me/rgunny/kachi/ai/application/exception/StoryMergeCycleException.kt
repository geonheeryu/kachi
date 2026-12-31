package me.rgunny.kachi.ai.application.exception

import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * story의 흡수 체인이 처음 자리로 돌아오는 실패.
 */
class StoryMergeCycleException(
    storyId: StoryId
) : AiException(
    errorCode = AiStoryErrorCode.STORY_MERGE_CYCLE,
    message = messageOf(AiStoryErrorCode.STORY_MERGE_CYCLE, "storyId=${storyId.value}")
)
