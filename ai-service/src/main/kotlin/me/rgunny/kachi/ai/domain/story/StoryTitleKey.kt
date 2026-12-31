package me.rgunny.kachi.ai.domain.story

/**
 * 표기만 다른 기사 제목을 같게 보는 비교 값.
 */
@JvmInline
value class StoryTitleKey private constructor(
    val value: String
) {
    companion object {
        private val SPACES = Regex("[\\s\\p{Z}]+")
        private val IGNORED = Regex("[ \"'`“”‘’「」『』]")

        /**
         * 기사 제목으로 비교 값을 만드는 함수.
         */
        fun of(title: String): StoryTitleKey {
            val spaced = title.replace(SPACES, " ").trim()
            val value = spaced.replace(IGNORED, "").lowercase()

            return StoryTitleKey(value.ifEmpty { spaced })
        }
    }
}
