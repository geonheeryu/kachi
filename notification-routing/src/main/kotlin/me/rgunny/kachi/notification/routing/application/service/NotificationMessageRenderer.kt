package me.rgunny.kachi.notification.routing.application.service

import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.ArticleExclusionReason
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.ExcludedArticle
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.LlmAttempt
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteExclusionCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteQuarantineCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteSummaryCommand
import me.rgunny.kachi.notification.routing.application.port.outbound.recipient.model.SubscribedKeyword
import org.slf4j.LoggerFactory
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 라우팅 입력을 사람이 읽을 알림 본문으로 옮기는 renderer.
 *
 * 채널별 포맷은 없다.
 * 본문이 [MAX_LENGTH]를 넘으면 끝을 잘라 [MAX_LENGTH]자로 맞추고 경고를 남긴다.
 */
object NotificationMessageRenderer {

    const val MAX_LENGTH = 2000
    private const val ELLIPSIS = "…"
    private const val QUARANTINES_API = "/api/v1/admin/ai/story-quarantines"
    private const val EXCLUDED_ARTICLES_API = "/api/v1/admin/ai/story-articles?status=EXCLUDED"
    private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Seoul"))
    private val log = LoggerFactory.getLogger(NotificationMessageRenderer::class.java)

    /**
     * 수신자 한 명의 요약 본문을 만든다.
     *
     * 머리에는 그 수신자가 구독한 키워드의 displayName을 canonicalKey 순으로 ", "로 이어 붙인다.
     * 꼬리의 시각은 한국 표준시의 `yyyy-MM-dd HH:mm`이다.
     */
    fun renderSummary(command: RouteSummaryCommand, subscribedKeywords: List<SubscribedKeyword>): String {
        val message = buildString {
            append('[')
            append(subscribedKeywords.sortedBy { it.canonicalKey }.joinToString(", ") { it.displayName })
            append("] ").append(command.title)
            append("\n\n").append(command.content)
            append("\n\n감성 ").append(command.sentiment.label)
            append(" · 기사 ").append(command.sourceNewsCount).append("건")
            append(" · ").append(TIME_FORMAT.format(command.createdAt))
        }
        return truncate(message, "summaryId=${command.summaryId}")
    }

    /**
     * story 격리 본문을 만드는 함수.
     *
     * 길이가 정해지지 않은 키워드와 기사는 운영 API 경로보다 뒤에 둔다.
     */
    fun renderQuarantine(command: RouteQuarantineCommand): String {
        val message = buildList {
            add("[story 격리] ${command.reason.label}")
            add("storyId: ${command.storyId}")
            add("격리 시각: ${TIME_FORMAT.format(command.quarantinedAt)}")
            add("미요약 기사: ${command.pendingArticleCount}건")
            command.oldestPendingAt?.let { add("가장 오래된 미요약 기사: ${TIME_FORMAT.format(it)}") }
            add("격리 목록: GET $QUARANTINES_API")
            add("격리 해제: POST $QUARANTINES_API/${command.storyId}/release")
            add(keywordLine(command.keywords))
            command.article?.let { article ->
                add("")
                add("격리를 일으킨 기사")
                addAll(articleLines(article.title, article.source, article.url, reason = null, article.attempts))
            }
            if (command.excludedArticles.isNotEmpty()) {
                add("")
                addAll(excludedArticleLines(command.excludedArticles))
            }
        }.joinToString("\n")
        return truncate(message, "quarantineId=${command.quarantineId}")
    }

    /**
     * 기사 제외 본문을 만드는 함수.
     *
     * 길이가 정해지지 않은 키워드와 기사는 운영 API 경로보다 뒤에 둔다.
     */
    fun renderExclusion(command: RouteExclusionCommand): String {
        val message = buildList {
            add("[기사 제외] 요약에서 기사 ${command.articles.size}건 제외")
            add("storyId: ${command.storyId}")
            add("미요약 기사: ${command.pendingArticleCount}건")
            add("제외 기사 목록: GET $EXCLUDED_ARTICLES_API")
            add(keywordLine(command.keywords))
            add("")
            addAll(excludedArticleLines(command.articles))
        }.joinToString("\n")
        return truncate(message, "storyId=${command.storyId} cutSeq=${command.cutSeq}")
    }

    private fun keywordLine(keywords: List<String>): String {
        return "키워드: ${keywords.sorted().joinToString(", ").ifEmpty { "없음" }}"
    }

    private fun excludedArticleLines(articles: List<ExcludedArticle>): List<String> {
        return listOf("제외한 기사 ${articles.size}건") +
            articles.flatMap { articleLines(it.title, it.source, it.url, it.reason, it.attempts) }
    }

    private fun articleLines(
        title: String,
        source: String,
        url: String,
        reason: ArticleExclusionReason?,
        attempts: List<LlmAttempt>,
    ): List<String> {
        return listOfNotNull(
            "- $title ($source)",
            "  $url",
            reason?.let { "  사유: ${it.label}" },
            attempts.takeIf { it.isNotEmpty() }?.let { "  모델별 실패: ${it.joinToString(", ", transform = ::attemptText)}" },
        )
    }

    private fun attemptText(attempt: LlmAttempt): String {
        return "${attempt.model} ${attempt.failureCode}" + attempt.httpStatus?.let { " (HTTP $it)" }.orEmpty()
    }

    private fun truncate(message: String, source: String): String {
        if (message.length <= MAX_LENGTH) {
            return message
        }
        log.warn("notification message truncated {} length={} max={}", source, message.length, MAX_LENGTH)
        return message.take(MAX_LENGTH - ELLIPSIS.length) + ELLIPSIS
    }
}
