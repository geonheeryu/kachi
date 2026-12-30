package me.rgunny.kachi.ai.application.exception

import java.util.UUID

/**
 * 운영 요청이 가리킨 기사의 사본이 없을 때의 실패.
 */
class StoryArticleNotFoundException(
    newsId: UUID
) : AiException(
    errorCode = AiStoryErrorCode.STORY_ARTICLE_NOT_FOUND,
    message = messageOf(AiStoryErrorCode.STORY_ARTICLE_NOT_FOUND, "newsId=$newsId")
)
