package me.rgunny.kachi.collector.adapter.outbound.news.naver

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@DisplayName("ArticleTitleMatcher")
class ArticleTitleMatcherTest {

    @Nested
    @DisplayName("matches()")
    inner class Matches {

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            value = [
                "이란, 호르무즈 봉쇄 경고 | 이란 호르무즈 봉쇄 경고",
                "\"NVIDIA\" 실적 발표 | “nvidia” 실적발표",
                "코스피 1,500 돌파 | 코스피 1500 돌파",
                "유가 2.5% 상승 | 유가 2.5% 상승…",
                "코스피 - 코스닥 동반 상승 | 코스피–코스닥 동반 상승",
                "금리 −3% | 금리 -3%",
                "금리 －3％ | 금리 -3%",
                "유가 하락⋯WTI 80달러 | 유가 하락…WTI 80달러",
                "'쿠바 공습은 1단계 |' | 쿠바 공습은 1단계",
                "트럼프 대통령이 이란과 다시 협상할 수 있다고 말했다 | 트럼프 대통령이 이란과 다시 협상할 수..."
            ]
        )
        @DisplayName("문장 부호와 공백, 대소문자, 줄인 끝만 다르면 같은 제목이다")
        fun matchSameTitle(title: String, naverTitle: String) {
            assertTrue(ArticleTitleMatcher.matches(title, naverTitle))
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            value = [
                "유가 2.5% 상승 | 유가 25% 상승",
                "금리 +3% | 금리 -3%",
                "금리 −3% | 금리 3%",
                "금리 ‐3% | 금리 3%",
                "금리 ＋3% | 금리 －3%",
                "금리 ±3% | 금리 3%",
                "물가 3~4% 상승 | 물가 34% 상승",
                "코스피 ▲3% | 코스피 ▼3%",
                "코스피 1%↑ 마감 | 코스피 1%↓ 마감",
                "코스피 3%⬆ | 코스피 3%⬇",
                "코스피 🔺3% | 코스피 🔻3%",
                "신용등급 A+ | 신용등급 A-",
                "이란, 호르무즈 봉쇄 경고 | 이란, 호르무즈 봉쇄 경고 철회",
                "이란 협상 재개 | 이란...",
                "?! | ..."
            ]
        )
        @DisplayName("부호와 기호와 소수점, 뒤에 이어지는 말이 다르거나 줄인 제목이 짧으면 다른 제목이다")
        fun rejectDifferentTitle(title: String, naverTitle: String) {
            assertFalse(ArticleTitleMatcher.matches(title, naverTitle))
        }
    }
}
