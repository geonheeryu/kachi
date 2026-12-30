package me.rgunny.kachi.ai.application.exception

import java.util.UUID
import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * 분리할 기사의 사본이 아직 없을 때의 실패.
 *
 * 그 기사를 붙인 이벤트가 기록되면 풀린다.
 */
class StoryArticleNotRecordedException(
    storyId: StoryId,
    newsIds: Collection<UUID>
) : AiException(
    errorCode = AiStoryErrorCode.STORY_ARTICLE_NOT_RECORDED,
    message = messageOf(AiStoryErrorCode.STORY_ARTICLE_NOT_RECORDED, "storyId=${storyId.value}, newsIds=$newsIds")
)
