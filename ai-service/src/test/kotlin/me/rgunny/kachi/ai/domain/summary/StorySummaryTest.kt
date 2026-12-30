package me.rgunny.kachi.ai.domain.summary

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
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
        assertEquals(1, summary.newArticleCount)
        assertEquals(1L..1L, summary.fromSeq..summary.throughSeq)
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
    @EnumSource(value = StoryDevelopmentKind::class, mode = EnumSource.Mode.EXCLUDE, names = ["NEW_STORY"])
    @DisplayName("둘째 버전부터는 새 정보가 없는 버전도 허용한다")
    fun laterVersionsAllowNoChange(kind: StoryDevelopmentKind) {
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
    @DisplayName("새 기사가 없거나 일련번호 범위보다 많은 버전은 만들 수 없다")
    fun rejectNewArticleCountOutOfRange() {
        assertFailsWith<IllegalArgumentException> {
            AiTestFixture.storySummary(newArticleCount = 0, sourceNewsCount = 1)
        }
        assertFailsWith<IllegalArgumentException> {
            AiTestFixture.storySummary(fromSeq = 3, throughSeq = 4, newArticleCount = 3)
        }
    }

    @Test
    @DisplayName("다른 사건으로 판정된 기사는 버전이 될 수 없다")
    fun rejectNewStoryVersion() {
        assertFailsWith<IllegalArgumentException> {
            AiTestFixture.storySummary(version = 2, developmentKind = StoryDevelopmentKind.NEW_STORY)
        }
    }

    @Test
    @DisplayName("DEVELOPMENT가 아닌 버전은 다음 버전의 전개 종류를 답하지 않는다")
    fun nonDevelopmentReceiverRejected() {
        val summary = AiTestFixture.storySummary(version = 2, developmentKind = StoryDevelopmentKind.NO_CHANGE)

        assertFailsWith<IllegalStateException> {
            summary.developmentKindOfNext(StoryDevelopmentKind.DEVELOPMENT, summary.content, summary.keywords)
        }
    }

    @Test
    @DisplayName("DEVELOPMENT 판정의 본문과 키워드가 가장 최근 DEVELOPMENT 버전과 같으면 NO_CHANGE다")
    fun sameContentDevelopmentBecomesNoChange() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                latestDevelopment.content,
                latestDevelopment.keywords
            )
        )
    }

    @Test
    @DisplayName("본문이 같아도 가장 최근 DEVELOPMENT 버전에 없던 키워드가 있으면 DEVELOPMENT 판정은 그대로다")
    fun sameContentWithNewKeywordKeepsDevelopment() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2, keywords = listOf("nvidia"))

        assertEquals(
            StoryDevelopmentKind.DEVELOPMENT,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                latestDevelopment.content,
                listOf(AiKeyword.of("nvidia"), AiKeyword.of("tsmc"))
            )
        )
    }

    @Test
    @DisplayName("본문이 같고 키워드가 줄기만 했으면 DEVELOPMENT 판정은 NO_CHANGE다")
    fun sameContentWithFewerKeywordsBecomesNoChange() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2, keywords = listOf("nvidia", "tsmc"))

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                latestDevelopment.content,
                listOf(AiKeyword.of("nvidia"))
            )
        )
    }

    @Test
    @DisplayName("키워드 순서만 다르면 새 키워드가 아니다")
    fun reorderedKeywordsAreNotNew() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2, keywords = listOf("nvidia", "tsmc"))

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                latestDevelopment.content,
                listOf(AiKeyword.of("tsmc"), AiKeyword.of("nvidia"))
            )
        )
    }

    @Test
    @DisplayName("앞뒤 공백만 다른 키워드는 새 키워드가 아니다")
    fun keywordWithSurroundingWhitespaceIsNotNew() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2, keywords = listOf("nvidia"))

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                latestDevelopment.content,
                listOf(AiKeyword.of("  nvidia\n"))
            )
        )
    }

    @Test
    @DisplayName("대소문자만 다른 키워드는 새 키워드다")
    fun keywordWithDifferentCaseIsNew() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2, keywords = listOf("nvidia"))

        assertEquals(
            StoryDevelopmentKind.DEVELOPMENT,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                latestDevelopment.content,
                listOf(AiKeyword.of("NVIDIA"))
            )
        )
    }

    @Test
    @DisplayName("앞뒤 공백만 다른 본문의 DEVELOPMENT 판정은 NO_CHANGE다")
    fun surroundingWhitespaceIsIgnored() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                "  ${latestDevelopment.content}\n",
                latestDevelopment.keywords
            )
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
                latestDevelopment.content.replaceFirst(" ", "  "),
                latestDevelopment.keywords
            )
        )
    }

    @Test
    @DisplayName("문장부호 하나가 더해진 본문의 DEVELOPMENT 판정은 그대로다")
    fun trailingPunctuationKeepsDevelopment() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.DEVELOPMENT,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                "${latestDevelopment.content}.",
                latestDevelopment.keywords
            )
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
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                content,
                latestDevelopment.keywords
            )
        )
    }

    @Test
    @DisplayName("가장 최근 DEVELOPMENT 버전과 다른 본문의 DEVELOPMENT 판정은 그대로다")
    fun differentContentKeepsDevelopment() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.DEVELOPMENT,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.DEVELOPMENT,
                "${latestDevelopment.content} 후속",
                latestDevelopment.keywords
            )
        )
    }

    @Test
    @DisplayName("NO_CHANGE 판정은 본문이 가장 최근 DEVELOPMENT 버전과 달라도 DEVELOPMENT로 올리지 않는다")
    fun noChangeKeptForDifferentContent() {
        val latestDevelopment = AiTestFixture.storySummary(version = 2)

        assertEquals(
            StoryDevelopmentKind.NO_CHANGE,
            latestDevelopment.developmentKindOfNext(
                StoryDevelopmentKind.NO_CHANGE,
                "${latestDevelopment.content} 후속",
                latestDevelopment.keywords
            )
        )
    }

    @Nested
    @DisplayName("ofRound()")
    inner class OfRound {

        private fun secondRound(kind: StoryDevelopmentKind, content: String): AiStory {
            val now = AiTestFixture.NOW

            return AiTestFixture.summarized(AiTestFixture.aiStory())
                .accept(null, now, AiTestFixture.SCHEDULE, now)
                .accept(null, now, AiTestFixture.SCHEDULE, now)
                .openRound(stepSize = 1, now = now)
                .applyStep(AiTestFixture.summaryStep(2, kind = kind, draft = AiTestFixture.summaryDraft("중간")), now)
                .applyStep(
                    AiTestFixture.summaryStep(
                        throughSeq = 3,
                        kind = StoryDevelopmentKind.NO_CHANGE,
                        draft = AiTestFixture.summaryDraft(content)
                    ),
                    now
                )
        }

        @Test
        @DisplayName("마지막 초안을 라운드의 범위와 누적 수, 호출들의 token 합으로 확정한다")
        fun confirmDraft() {
            val latest = AiTestFixture.storySummary()
            val story = secondRound(StoryDevelopmentKind.DEVELOPMENT, "후속 본문")

            val summary = StorySummary.ofRound(story, latest, latest, AiTestFixture.NOW)

            assertEquals(2, summary.version)
            assertEquals(2L..3L, summary.fromSeq..summary.throughSeq)
            assertEquals(2, summary.newArticleCount)
            assertEquals(3, summary.sourceNewsCount)
            assertEquals("후속 본문", summary.content)
            assertEquals(StoryDevelopmentKind.DEVELOPMENT, summary.developmentKind)
            assertEquals(AiTestFixture.TOKEN_USAGE + AiTestFixture.TOKEN_USAGE, summary.tokenUsage)
        }

        @Test
        @DisplayName("반영한 묶음이 모두 NO_CHANGE면 버전도 NO_CHANGE다")
        fun noChangeRound() {
            val latest = AiTestFixture.storySummary()
            val story = secondRound(StoryDevelopmentKind.NO_CHANGE, "다른 본문")

            assertEquals(
                StoryDevelopmentKind.NO_CHANGE,
                StorySummary.ofRound(story, latest, latest, AiTestFixture.NOW).developmentKind
            )
        }

        @Test
        @DisplayName("새 전개가 있는 라운드도 본문이 가장 최근 DEVELOPMENT 버전과 같으면 NO_CHANGE다")
        fun sameContentRound() {
            val latest = AiTestFixture.storySummary()
            val story = secondRound(StoryDevelopmentKind.DEVELOPMENT, latest.content)

            assertEquals(
                StoryDevelopmentKind.NO_CHANGE,
                StorySummary.ofRound(story, latest, latest, AiTestFixture.NOW).developmentKind
            )
        }

        @Test
        @DisplayName("범위를 모두 읽지 않은 라운드는 버전이 될 수 없다")
        fun rejectUnfinishedRound() {
            val now = AiTestFixture.NOW
            val story = AiTestFixture.aiStory()
                .accept(null, now, AiTestFixture.SCHEDULE, now)
                .openRound(stepSize = 1, now = now)
                .applyStep(AiTestFixture.summaryStep(1), now)

            assertFailsWith<IllegalArgumentException> { StorySummary.ofRound(story, null, null, now) }
        }

        @Test
        @DisplayName("story의 최신 버전이 아닌 버전을 직전 버전으로 받으면 거부한다")
        fun rejectOtherLatest() {
            val story = secondRound(StoryDevelopmentKind.DEVELOPMENT, "후속 본문")

            assertFailsWith<IllegalArgumentException> { StorySummary.ofRound(story, null, null, AiTestFixture.NOW) }
        }

        @Test
        @DisplayName("초안이 없는 라운드는 버전이 될 수 없다")
        fun rejectWithoutDraft() {
            val story = AiTestFixture.aiStory().openRound(stepSize = 1, now = AiTestFixture.NOW)

            assertFailsWith<IllegalArgumentException> {
                StorySummary.ofRound(story, null, null, AiTestFixture.NOW)
            }
        }
    }
}
