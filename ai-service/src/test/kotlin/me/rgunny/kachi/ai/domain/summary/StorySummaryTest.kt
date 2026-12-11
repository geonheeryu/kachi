package me.rgunny.kachi.ai.domain.summary

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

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
    @EnumSource(value = StoryDevelopmentKind::class, mode = EnumSource.Mode.EXCLUDE, names = ["DEVELOPMENT"])
    @DisplayName("DEVELOPMENT가 아닌 버전은 다음 버전의 전개 종류를 답하지 않는다")
    fun nonDevelopmentReceiverRejected(kind: StoryDevelopmentKind) {
        val summary = AiTestFixture.storySummary(version = 2, developmentKind = kind)

        assertFailsWith<IllegalStateException> {
            summary.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, summary.content)
        }
    }

    @Test
    @DisplayName("DEVELOPMENT 판정의 본문이 가장 최근 DEVELOPMENT 버전과 같으면 NO_CHANGE다")
    fun sameContentDevelopmentBecomesNoChange() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            latestDevelopment.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, latestDevelopment.content)
        )
    }

    @Test
    @DisplayName("앞뒤 공백만 다른 본문의 DEVELOPMENT 판정은 NO_CHANGE다")
    fun surroundingWhitespaceIsIgnored() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            latestDevelopment.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, "  ${latestDevelopment.content}\n")
        )
    }

    @Test
    @DisplayName("안쪽 공백 하나가 더해진 본문의 DEVELOPMENT 판정은 그대로다")
    fun innerWhitespaceKeepsDevelopment() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.DEVELOPMENT,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                latestDevelopment.content.replaceFirst(" ", "  ")
            )
        )
    }

    @Test
    @DisplayName("문장부호 하나가 더해진 본문의 DEVELOPMENT 판정은 그대로다")
    fun trailingPunctuationKeepsDevelopment() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.DEVELOPMENT,
            latestDevelopment.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, "${latestDevelopment.content}.")
        )
    }

    @Test
    @DisplayName("첫 글자의 대소문자만 다른 본문의 DEVELOPMENT 판정은 그대로다")
    fun letterCaseKeepsDevelopment() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)
        val content = latestDevelopment.content.replaceFirstChar {
            if (it.isLowerCase()) it.uppercaseChar() else it.lowercaseChar()
        }

        assertEquals(
            StoryDevelopmentKind.DEVELOPMENT,
            latestDevelopment.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, content)
        )
    }

    @Test
    @DisplayName("가장 최근 DEVELOPMENT 버전과 다른 본문의 DEVELOPMENT 판정은 그대로다")
    fun differentContentKeepsDevelopment() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.DEVELOPMENT,
            latestDevelopment.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, "${latestDevelopment.content} 후속")
        )
    }

    @Test
    @DisplayName("NEW_STORY 판정은 본문이 가장 최근 DEVELOPMENT 버전과 같아도 그대로다")
    fun newStoryKeptForSameContent() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.NEW_STORY,
            latestDevelopment.developmentKindOfNext(StoryDevelopmentKind.NEW_STORY, latestDevelopment.content)
        )
    }

    @Test
    @DisplayName("NO_CHANGE 판정은 본문이 가장 최근 DEVELOPMENT 버전과 달라도 DEVELOPMENT로 올리지 않는다")
    fun noChangeKeptForDifferentContent() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            latestDevelopment.developmentKindOfNext(StoryDevelopmentKind.NO_CHANGE, "${latestDevelopment.content} 후속")
        )
    }
}
