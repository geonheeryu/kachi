package me.rgunny.kachi.collector.domain

/**
 * 기사의 발췌문(provider가 기사와 함께 주는 짧은 설명이며 본문이 아님).
 */
@JvmInline
value class NewsExcerpt private constructor(
    val value: String
) {
    companion object {
        const val MAX_LENGTH = 1000

        private val WHITESPACE = Regex("[\\s\\p{Z}]+")

        /**
         * 공백을 정리하고 [MAX_LENGTH]를 넘는 부분을 잘라 발췌문을 만드는 함수.
         */
        fun of(value: String): NewsExcerpt {
            val normalized = value.replace(WHITESPACE, " ").trim()

            require(normalized.isNotEmpty()) { "발췌문은 빈 값일 수 없습니다" }

            return NewsExcerpt(normalized.take(MAX_LENGTH))
        }
    }
}
