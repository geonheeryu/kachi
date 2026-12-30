package me.rgunny.kachi.ai.application.exception

import java.util.UUID
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus

/**
 * 제외되지 않은 기사를 되돌리거나 확인하려 할 때의 실패.
 */
class StoryArticleNotExcludedException(
    newsId: UUID,
    status: AiStoryArticleStatus
) : AiException(
    errorCode = AiStoryErrorCode.STORY_ARTICLE_NOT_EXCLUDED,
    message = messageOf(AiStoryErrorCode.STORY_ARTICLE_NOT_EXCLUDED, "newsId=$newsId, status=$status")
)
