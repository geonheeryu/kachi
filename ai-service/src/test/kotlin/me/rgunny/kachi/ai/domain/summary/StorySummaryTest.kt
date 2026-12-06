package me.rgunny.kachi.ai.domain.summary

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("StorySummary")
class StorySummaryTest {

    @Test
    @DisplayName("버전과 반영 기사, 누적 수를 담아 만든다")
    fun createSummary() {
        val summary = AiTestFixture.storySummary(version = 2, sourceNewsCount = 5)

        assertEquals(2, summary.version)
        assertEquals(5, summary.sourceNewsCount)
        assertEquals(listOf(AiTestFixture.NEWS_ID), summary.newNewsIds)
    }

    @ParameterizedTest
    @EnumSource(value = StoryDevelopmentKind::class, mode = EnumSource.Mode.EXCLUDE, names = ["DEVELOPMENT"])
    @DisplayName("첫 버전은 DEVELOPMENT만 허용한다")
    fun firstVersionMustBeDevelopment(kind: StoryDevelopmentKind) {
        assertFailsWith<IllegalArgumentException> {
            AiTestFixture.storySummary(version = 1, developmentKind = kind)
        }
    }

    @ParameterizedTest
    @EnumSource(StoryDevelopmentKind::class)
    @DisplayName("둘째 버전부터는 어느 전개든 허용한다")
    fun laterVersionsAllowAnyKind(kind: StoryDevelopmentKind) {
        assertEquals(kind, AiTestFixture.storySummary(version = 2, developmentKind = kind).developmentKind)
    }

    @Test
    @DisplayName("누적 기사 수는 새 기사 수보다 작을 수 없다")
    fun rejectSmallerSourceCount() {
        assertFailsWith<IllegalArgumentException> {
            AiTestFixture.storySummary(sourceNewsCount = 0)
        }
    }

    @Test
    @DisplayName("새 기사 없는 버전은 만들 수 없다")
    fun rejectEmptyNewNewsIds() {
        assertFailsWith<IllegalArgumentException> {
            AiTestFixture.storySummary(newNewsIds = emptyList(), sourceNewsCount = 1)
        }
    }

    @ParameterizedTest
    @EnumSource(StoryDevelopmentKind::class)
    @DisplayName("DEVELOPMENT 판정의 본문이 직전 버전과 같으면 직전 버전의 종류와 무관하게 NO_CHANGE다")
    fun sameContentDevelopmentBecomesNoChange(previousKind: StoryDevelopmentKind) {
        val previous = AiTestFixture.storySummary(version = 2, developmentKind = previousKind)

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            previous.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, "story 요약 본문")
        )
    }

    @Test
    @DisplayName("앞뒤 공백만 다른 본문의 DEVELOPMENT 판정은 NO_CHANGE다")
    fun surroundingWhitespaceIsIgnored() {
        val previous = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            previous.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, "  story 요약 본문\n")
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["story  요약 본문", "story 요약 본문.", "Story 요약 본문"])
    @DisplayName("글자 하나라도 다른 본문의 DEVELOPMENT 판정은 그대로다")
    fun differentContentKeepsDevelopment(content: String) {
        val previous = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.DEVELOPMENT,
            previous.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, content)
        )
    }

    @ParameterizedTest
    @EnumSource(StoryDevelopmentKind::class)
    @DisplayName("직전 버전의 종류와 무관하게 다른 본문의 DEVELOPMENT 판정은 그대로다")
    fun differentContentKeepsDevelopmentForAnyPreviousKind(previousKind: StoryDevelopmentKind) {
        val previous = AiTestFixture.storySummary(version = 2, developmentKind = previousKind)

        assertEquals(
            StoryDevelopmentKind.DEVELOPMENT,
            previous.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, "story 요약 본문 후속")
        )
    }

    @ParameterizedTest
    @EnumSource(StoryDevelopmentKind::class)
    @DisplayName("NEW_STORY 판정은 본문이 직전 버전과 같아도 그대로다")
    fun newStoryKeptForSameContent(previousKind: StoryDevelopmentKind) {
        val previous = AiTestFixture.storySummary(version = 2, developmentKind = previousKind)

        assertEquals(
            StoryDevelopmentKind.NEW_STORY,
            previous.developmentKindOfNext(StoryDevelopmentKind.NEW_STORY, "story 요약 본문")
        )
    }

    @ParameterizedTest
    @EnumSource(StoryDevelopmentKind::class)
    @DisplayName("NO_CHANGE 판정은 본문이 직전 버전과 달라도 DEVELOPMENT로 올리지 않는다")
    fun noChangeKeptForDifferentContent(previousKind: StoryDevelopmentKind) {
        val previous = AiTestFixture.storySummary(version = 2, developmentKind = previousKind)

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            previous.developmentKindOfNext(StoryDevelopmentKind.NO_CHANGE, "story 요약 본문 후속")
        )
    }
}
