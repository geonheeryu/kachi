package me.rgunny.kachi.collector.adapter.outbound.news.naver

/**
 * 다른 provider가 준 기사 제목과 Naver의 기사 제목이 같은지 비교하는 규칙.
 */
object ArticleTitleMatcher {

    // 줄인 제목을 앞부분만으로 같다고 볼 수 있는 가장 짧은 길이
    private const val MIN_TRUNCATED_LENGTH = 15

    // 빼기 부호로 쓰는 다른 문자
    private val MINUS = Regex("[−–]")

    // 뜻을 바꾸는 부호(소수점, 숫자 앞과 영문자 뒤의 -, +, 화살표)를 뺀 문장 부호와 공백
    private val IGNORED = Regex("""(?<!\d)\.|\.(?!\d)|(?<![A-Za-z])-(?!\d)|[^\p{L}\p{N}.+\-↑↓▲▼△▽]""")

    /**
     * [naverTitle]이 [title]과 같은 제목인지 판정하는 함수.
     *
     * Naver는 긴 제목을 `...`로 줄인다.
     */
    fun matches(title: String, naverTitle: String): Boolean {
        val truncated = naverTitle.endsWith("...") || naverTitle.endsWith("…")
        val key = keyOf(title)
        val naverKey = keyOf(naverTitle.trimEnd('.', '…'))
        if (truncated && naverKey.length >= MIN_TRUNCATED_LENGTH) {
            return key.startsWith(naverKey)
        }

        return key.isNotEmpty() && key == naverKey
    }

    private fun keyOf(title: String): String {
        return title.replace(MINUS, "-").replace(IGNORED, "").lowercase()
    }
}
