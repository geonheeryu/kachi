package me.rgunny.kachi.ai.domain.story

import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StoryTitleKey")
class StoryTitleKeyTest {

    @Test
    @DisplayName("공백, 따옴표, 대소문자만 다른 제목은 같다")
    fun ignoreNotation() {
        assertEquals(
            StoryTitleKey.of("\"NVIDIA\" 신제품  공개"),
            StoryTitleKey.of("‘Nvidia’ 신제품 공개")
        )
        assertEquals(
            StoryTitleKey.of("NVIDIA 신제품 공개"),
            StoryTitleKey.of("NVIDIA\u00A0신제품\u3000공개")
        )
    }

    @Test
    @DisplayName("제목의 ' - ' 뒤가 다르면 다른 제목이다")
    fun keepTextAfterDash() {
        assertNotEquals(StoryTitleKey.of("코스피 상승 - 1보"), StoryTitleKey.of("코스피 상승 - 2보"))
    }

    @Test
    @DisplayName("숫자의 부호나 소수점이 다르면 다른 제목이다")
    fun keepSignAndDecimalPoint() {
        assertNotEquals(StoryTitleKey.of("코스피 +1.2%"), StoryTitleKey.of("코스피 -1.2%"))
        assertNotEquals(StoryTitleKey.of("코스피 1.2%"), StoryTitleKey.of("코스피 12%"))
    }

    @Test
    @DisplayName("따옴표뿐인 제목은 서로 다른 제목과 섞이지 않는다")
    fun keepQuotesOnlyTitle() {
        assertEquals("\"\"", StoryTitleKey.of("\"\"").value)
    }
}
