package me.rgunny.kachi.collector.domain

/**
 * 앞뒤 공백을 지운 기사 제목.
 */
@JvmInline
value class NewsTitle private constructor(
    val value: String
) {
    companion object {

        fun of(value: String): NewsTitle {
            val normalized = value.trim()

            require(normalized.isNotBlank()) { "뉴스 제목은 빈 값일 수 없습니다" }

            return NewsTitle(normalized)
        }
    }
}
