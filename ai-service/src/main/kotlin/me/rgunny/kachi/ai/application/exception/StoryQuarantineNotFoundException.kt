package me.rgunny.kachi.ai.application.exception

import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * 운영 요청이 가리킨 story의 격리 기록이 없을 때의 실패.
 */
class StoryQuarantineNotFoundException(
    storyId: StoryId
) : AiException(
    errorCode = AiStoryQuarantineErrorCode.STORY_QUARANTINE_NOT_FOUND,
    message = messageOf(
        AiStoryQuarantineErrorCode.STORY_QUARANTINE_NOT_FOUND,
        "storyId=${storyId.value}"
    )
)
