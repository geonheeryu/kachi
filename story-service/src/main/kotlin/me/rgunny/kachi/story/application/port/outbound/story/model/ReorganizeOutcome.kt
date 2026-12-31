package me.rgunny.kachi.story.application.port.outbound.story.model

/**
 * story 재편성 쓰기의 결과.
 */
enum class ReorganizeOutcome {

    /** 관련 story·기사·outbox를 함께 저장한 결과. */
    REORGANIZED,

    /** story가 그사이 바뀌었거나 같은 병합이 이미 기록돼 아무것도 쓰지 않은 결과. */
    STORY_CHANGED,

    /** 같은 요청을 이미 처리해 아무것도 쓰지 않은 결과. */
    REQUEST_ALREADY_PROCESSED
}
