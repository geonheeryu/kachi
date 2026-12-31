package me.rgunny.kachi.ai.application.exception

import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * story의 흡수 체인이 처음 자리로 돌아오는 실패.
 *
 * 같은 이벤트를 다시 처리해도 결과가 같다.
 */
class StoryMergeCycleException(
    storyId: StoryId
) : AiException(
    errorCode = AiStoryErrorCode.STORY_MERGE_CYCLE,
    message = messageOf(AiStoryErrorCode.STORY_MERGE_CYCLE, "storyId=${storyId.value}")
)
