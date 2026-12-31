package me.rgunny.kachi.ai.application.exception

import java.util.UUID
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus

/**
 * 이미 요약했거나 요약에서 빠져 있는 기사를 빼려 할 때의 실패.
 */
class StoryArticleNotExcludableException(
    newsId: UUID,
    status: AiStoryArticleStatus
) : AiException(
    errorCode = AiStoryErrorCode.STORY_ARTICLE_NOT_EXCLUDABLE,
    message = messageOf(AiStoryErrorCode.STORY_ARTICLE_NOT_EXCLUDABLE, "newsId=$newsId, status=$status")
)
