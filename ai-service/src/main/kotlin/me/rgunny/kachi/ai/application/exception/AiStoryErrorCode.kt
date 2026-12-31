package me.rgunny.kachi.ai.application.exception

/**
 * story 사본 처리 에러 코드.
 */
enum class AiStoryErrorCode(
    override val code: String,
    override val message: String
) : AiErrorCode {
    STORY_RECORD_CONFLICT_EXHAUSTED(
        code = "STORY_RECORD_CONFLICT_EXHAUSTED",
        message = "story 상태 경합이 재시도 상한을 넘었습니다"
    ),
    STORY_MERGE_CYCLE(
        code = "STORY_MERGE_CYCLE",
        message = "story 흡수 체인에 순환이 있습니다"
    ),
    STORY_ARTICLE_NOT_RECORDED(
        code = "STORY_ARTICLE_NOT_RECORDED",
        message = "분리할 기사의 사본이 없습니다"
    ),
    STORY_ARTICLE_NOT_FOUND(
        code = "STORY_ARTICLE_NOT_FOUND",
        message = "story 기사가 없습니다"
    ),
    STORY_ARTICLE_NOT_EXCLUDED(
        code = "STORY_ARTICLE_NOT_EXCLUDED",
        message = "요약에서 제외한 기사가 아닙니다"
    ),
    STORY_ARTICLE_NOT_EXCLUDABLE(
        code = "STORY_ARTICLE_NOT_EXCLUDABLE",
        message = "요약을 기다리는 기사가 아니라 뺄 수 없습니다"
    )
}
