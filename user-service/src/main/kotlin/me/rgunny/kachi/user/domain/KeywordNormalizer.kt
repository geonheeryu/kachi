package me.rgunny.kachi.user.domain

import java.text.Normalizer
import java.util.Locale

/**
 * 키워드 원문을 canonical 문자열로 정규화하는 규칙.
 */
object KeywordNormalizer {

    private val WHITESPACES = Regex("\\s+")

    /** 원문을 정규화하는 함수(구두점만 있는 입력이면 빈 문자열). */
    fun normalize(raw: String): String {
        val folded = Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .trim()
            .replace(WHITESPACES, " ")
            .lowercase(Locale.ROOT)

        return folded.trim { isPunctuation(it) }.trim()
    }

    private fun isPunctuation(ch: Char): Boolean {
        return when (Character.getType(ch)) {
            Character.CONNECTOR_PUNCTUATION.toInt(),
            Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt() -> true
            else -> false
        }
    }
}
