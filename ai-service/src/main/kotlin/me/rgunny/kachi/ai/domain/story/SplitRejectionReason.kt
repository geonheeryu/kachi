package me.rgunny.kachi.ai.domain.story

/**
 * 기사 분리 요청이 거절된 사유.
 *
 * @property conclusive 다시 요청해도 같은 답이 돌아오는 사유인지
 */
enum class SplitRejectionReason(val conclusive: Boolean) {

    /** 남는 기사와 충분히 비슷한 기사. */
    TOO_SIMILAR(conclusive = true),

    /** story의 기사 전부. */
    ALL_ARTICLES(conclusive = true),

    /** 자동 분리를 막아 둔 story. */
    AUTO_SPLIT_DISABLED(conclusive = true),

    /** 병합 없이 닫힌 story. */
    STORY_CLOSED(conclusive = true),

    /** 다른 story에 흡수된 story. */
    STORY_MERGED(conclusive = false),

    /** 요청한 story에 없는 기사. */
    NOT_IN_STORY(conclusive = false)
}
