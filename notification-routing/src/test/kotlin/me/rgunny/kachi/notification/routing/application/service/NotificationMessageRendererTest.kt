package me.rgunny.kachi.notification.routing.application.service

import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.ArticleExclusionReason
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.ExcludedArticle
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.FailedArticle
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.LlmAttempt
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.RouteExclusionCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.RouteQuarantineCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.StoryQuarantineReason
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteSummaryCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.SummarySentiment
import me.rgunny.kachi.notification.routing.application.port.outbound.recipient.model.SubscribedKeyword
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@DisplayName("NotificationMessageRenderer")
class NotificationMessageRendererTest {

    private val nvidia = SubscribedKeyword("nvidia", "NVIDIA")
    private val tsmc = SubscribedKeyword("tsmc", "TSMC")
    private val attempts = listOf(
        LlmAttempt("llama", "LLM_REQUEST_REJECTED", 400),
        LlmAttempt("qwen", "LLM_TIMEOUT", httpStatus = null),
    )

    @Test
    @DisplayName("요약 본문은 구독 키워드·제목·내용·감성·기사 수·시각 순이다")
    fun renderSummary() {
        val message = NotificationMessageRenderer.renderSummary(summaryCommand(), listOf(nvidia, tsmc))

        assertEquals(
            "[NVIDIA, TSMC] NVIDIA and TSMC expand partnership\n\nNVIDIA and TSMC announced a new plant.\n\n감성 긍정 · 기사 3건 · 2026-06-13 09:00",
            message,
        )
    }

    @ParameterizedTest
    @CsvSource("POSITIVE, 긍정", "NEUTRAL, 중립", "NEGATIVE, 부정", "UNKNOWN, 미분류")
    @DisplayName("감성은 한국어 표기로 적는다")
    fun renderSentimentLabel(sentiment: SummarySentiment, label: String) {
        val message = NotificationMessageRenderer.renderSummary(summaryCommand(sentiment = sentiment), listOf(nvidia))

        assertTrue(message.contains("감성 $label · "))
    }

    @Test
    @DisplayName("머리의 displayName은 받은 순서가 아니라 canonicalKey 순이다")
    fun sortByCanonicalKey() {
        val message = NotificationMessageRenderer.renderSummary(
            summaryCommand(),
            listOf(SubscribedKeyword("zeta", "Alpha Corp"), SubscribedKeyword("alpha", "Zeta Inc")),
        )

        assertTrue(message.startsWith("[Zeta Inc, Alpha Corp] "))
    }

    @Test
    @DisplayName("머리는 수신자가 구독한 키워드만 담는다")
    fun headerHasOnlySubscribedKeywords() {
        val message = NotificationMessageRenderer.renderSummary(summaryCommand(), listOf(tsmc))

        assertTrue(message.startsWith("[TSMC] NVIDIA and TSMC expand partnership"))
    }

    @Test
    @DisplayName("격리 본문은 사유, 운영 API 경로, 키워드, 격리를 일으킨 기사, 제외한 기사 순이다")
    fun renderQuarantine() {
        val message = NotificationMessageRenderer.renderQuarantine(quarantineCommand())

        assertEquals(
            """
            [story 격리] 같은 입력의 요약 실패 반복
            storyId: story-1
            격리 시각: 2026-06-13 09:00
            미요약 기사: 5건
            가장 오래된 미요약 기사: 2026-06-13 08:00
            격리 목록: GET /api/v1/admin/ai/story-quarantines
            격리 해제: POST /api/v1/admin/ai/story-quarantines/story-1/release
            키워드: nvidia, tsmc

            격리를 일으킨 기사
            - NVIDIA plant delayed (NAVER)
              https://news.example.com/4
              모델별 실패: llama LLM_REQUEST_REJECTED (HTTP 400), qwen LLM_TIMEOUT

            제외한 기사 1건
            - TSMC earnings (GOOGLE)
              https://news.example.com/1
              사유: 모든 모델이 이 기사의 입력을 처리하지 못함
              모델별 실패: llama LLM_REQUEST_REJECTED (HTTP 400), qwen LLM_TIMEOUT
            """.trimIndent(),
            message,
        )
    }

    @Test
    @DisplayName("격리 본문에서 없는 값의 줄은 빠지고 키워드가 없으면 없음으로 적는다")
    fun renderQuarantineWithoutOptionalValues() {
        val message = NotificationMessageRenderer.renderQuarantine(
            quarantineCommand(
                reason = StoryQuarantineReason.ROUND_INCONSISTENT,
                keywords = emptyList(),
                article = null,
                oldestPendingAt = null,
                excludedArticles = emptyList(),
            )
        )

        assertEquals(
            """
            [story 격리] 요약한 기사 수와 저장된 기사 수의 반복된 어긋남
            storyId: story-1
            격리 시각: 2026-06-13 09:00
            미요약 기사: 5건
            격리 목록: GET /api/v1/admin/ai/story-quarantines
            격리 해제: POST /api/v1/admin/ai/story-quarantines/story-1/release
            키워드: 없음
            """.trimIndent(),
            message,
        )
    }

    @Test
    @DisplayName("기사 제외 본문은 미요약 수, 운영 API 경로, 키워드, 제외한 기사 순이고 시도가 없는 기사는 실패 줄이 없다")
    fun renderExclusion() {
        val message = NotificationMessageRenderer.renderExclusion(
            RouteExclusionCommand(
                storyId = "story-1",
                cutSeq = 7,
                keywords = listOf("tsmc", "nvidia"),
                articles = listOf(
                    excludedArticle(),
                    excludedArticle().copy(reason = ArticleExclusionReason.INVALID_DRAFT, attempts = emptyList()),
                ),
                pendingArticleCount = 2,
            )
        )

        assertEquals(
            """
            [기사 제외] 요약에서 기사 2건 제외
            storyId: story-1
            미요약 기사: 2건
            제외 기사 목록: GET /api/v1/admin/ai/story-articles?status=EXCLUDED
            키워드: nvidia, tsmc

            제외한 기사 2건
            - TSMC earnings (GOOGLE)
              https://news.example.com/1
              사유: 모든 모델이 이 기사의 입력을 처리하지 못함
              모델별 실패: llama LLM_REQUEST_REJECTED (HTTP 400), qwen LLM_TIMEOUT
            - TSMC earnings (GOOGLE)
              https://news.example.com/1
              사유: 모델의 응답으로 요약을 만들지 못함
            """.trimIndent(),
            message,
        )
    }

    @Test
    @DisplayName("요약 본문이 2000자를 넘으면 잘라내고 끝에 말줄임을 붙인다")
    fun truncateSummary() {
        val message = NotificationMessageRenderer.renderSummary(summaryCommand(content = "x".repeat(3000)), listOf(nvidia))

        assertEquals(NotificationMessageRenderer.MAX_LENGTH, message.length)
        assertTrue(message.endsWith("…"))
    }

    @Test
    @DisplayName("격리와 기사 제외 본문이 2000자를 넘으면 뒤를 잘라 운영 API 경로를 남긴다")
    fun truncateStoryProblem() {
        val articles = List(30) { excludedArticle() }

        val quarantine = NotificationMessageRenderer.renderQuarantine(quarantineCommand(excludedArticles = articles))
        val exclusion = NotificationMessageRenderer.renderExclusion(
            RouteExclusionCommand("story-1", 7, List(300) { "keyword-$it" }, articles, pendingArticleCount = 2)
        )

        listOf(quarantine, exclusion).forEach { message ->
            assertEquals(NotificationMessageRenderer.MAX_LENGTH, message.length)
            assertTrue(message.endsWith("…"))
        }
        assertTrue(quarantine.contains("POST /api/v1/admin/ai/story-quarantines/story-1/release"))
        assertTrue(exclusion.contains("GET /api/v1/admin/ai/story-articles?status=EXCLUDED"))
    }

    @Test
    @DisplayName("2000자 이하는 그대로 둔다")
    fun keepWithinLimit() {
        val prefixLength = NotificationMessageRenderer.renderSummary(summaryCommand(content = ""), listOf(nvidia)).length
        val message = NotificationMessageRenderer.renderSummary(
            summaryCommand(content = "x".repeat(NotificationMessageRenderer.MAX_LENGTH - prefixLength)),
            listOf(nvidia),
        )

        assertEquals(NotificationMessageRenderer.MAX_LENGTH, message.length)
        assertTrue(message.endsWith("2026-06-13 09:00"))
    }

    private fun quarantineCommand(
        reason: StoryQuarantineReason = StoryQuarantineReason.REPEATED_INPUT_FAILURE,
        keywords: List<String> = listOf("tsmc", "nvidia"),
        article: FailedArticle? = FailedArticle("NVIDIA plant delayed", "NAVER", "https://news.example.com/4", attempts),
        oldestPendingAt: Instant? = NOW.minusSeconds(3600),
        excludedArticles: List<ExcludedArticle> = listOf(excludedArticle()),
    ): RouteQuarantineCommand {
        return RouteQuarantineCommand(
            quarantineId = "quarantine-1",
            storyId = "story-1",
            reason = reason,
            keywords = keywords,
            article = article,
            pendingArticleCount = 5,
            oldestPendingAt = oldestPendingAt,
            excludedArticles = excludedArticles,
            quarantinedAt = NOW,
        )
    }

    private fun excludedArticle(): ExcludedArticle {
        return ExcludedArticle(
            title = "TSMC earnings",
            source = "GOOGLE",
            url = "https://news.example.com/1",
            reason = ArticleExclusionReason.INPUT_FAILURE,
            attempts = attempts,
        )
    }

    private fun summaryCommand(
        content: String = "NVIDIA and TSMC announced a new plant.",
        sentiment: SummarySentiment = SummarySentiment.POSITIVE,
    ): RouteSummaryCommand {
        return RouteSummaryCommand(
            summaryId = "summary-1",
            storyId = "story-1",
            version = 1,
            keywords = listOf("nvidia", "tsmc"),
            title = "NVIDIA and TSMC expand partnership",
            content = content,
            sentiment = sentiment,
            sourceNewsCount = 3,
            earliestCollectedAt = NOW.minusSeconds(600),
            createdAt = NOW,
        )
    }
}
