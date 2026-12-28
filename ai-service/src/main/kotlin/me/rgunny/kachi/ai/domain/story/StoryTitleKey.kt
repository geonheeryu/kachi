package me.rgunny.kachi.ai.domain.story

/**
 * 표기만 다른 기사 제목을 같게 보는 비교 값.
 *
 * 숫자의 부호와 소수점은 남아 `+1.2%`와 `-1.2%`는 다른 값이다.
 */
@JvmInline
value class StoryTitleKey private constructor(
    val value: String
) {
    companion object {
        private const val GOOGLE = "GOOGLE"
        private const val PUBLISHER_SEPARATOR = " - "
        private val SPACES = Regex("[\\s\\p{Z}]+")
        private val IGNORED = Regex("[ \"'`“”‘’「」『』]")

        /**
         * 기사의 출처와 제목으로 비교 값을 만드는 함수.
         */
        fun of(source: String, title: String): StoryTitleKey {
            val spaced = title.replace(SPACES, " ").trim()
            // Google이 제목 끝에 붙이는 매체 이름
            val headline = if (source == GOOGLE) spaced.substringBeforeLast(PUBLISHER_SEPARATOR) else spaced
            val value = headline.replace(IGNORED, "").lowercase()

            return StoryTitleKey(value.ifEmpty { spaced })
        }
    }
}
