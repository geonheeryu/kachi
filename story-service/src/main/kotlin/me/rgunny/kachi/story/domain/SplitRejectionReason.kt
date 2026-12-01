package me.rgunny.kachi.story.domain

/**
 * 분리 요청을 거절한 사유.
 */
enum class SplitRejectionReason {
    /** 요청 기사들과 남는 기사들의 centroid가 병합 임계값 이상으로 가까운 요청. */
    TOO_SIMILAR,

    /** story의 기사 전부를 떼어 달라는 요청. */
    ALL_ARTICLES,

    /** 자동 분리를 막아 둔 story에 대한 요청. */
    AUTO_SPLIT_DISABLED,

    /** 병합 없이 닫힌 story에 대한 요청. */
    STORY_CLOSED,

    /** 다른 story에 흡수된 story에 대한 요청. */
    STORY_MERGED,

    /** 그 story에 없는 기사에 대한 요청. */
    NOT_IN_STORY
}
