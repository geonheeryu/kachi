package me.rgunny.kachi.ai.domain.story

/**
 * 표기만 다른 기사 제목을 같은 값으로 비교하는 열쇠.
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
        private val IGNORED = Regex("[\\s\"'`“”‘’「」『』]")

        /**
         * 기사의 출처와 제목으로 열쇠를 만드는 함수.
         */
        fun of(source: String, title: String): StoryTitleKey {
            // Google이 제목 끝에 붙이는 매체 이름
            val headline = if (source == GOOGLE) title.substringBeforeLast(PUBLISHER_SEPARATOR) else title
            val value = headline.replace(IGNORED, "").lowercase()

            return StoryTitleKey(value.ifEmpty { title.trim() })
        }
    }
}
