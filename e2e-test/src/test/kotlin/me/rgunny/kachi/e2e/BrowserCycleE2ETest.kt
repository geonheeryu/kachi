package me.rgunny.kachi.e2e

import java.util.UUID
import kotlin.test.assertEquals
import me.rgunny.kachi.e2e.support.ChromeScript
import me.rgunny.kachi.e2e.support.KafkaSupport
import me.rgunny.kachi.e2e.support.NotificationStore
import me.rgunny.kachi.e2e.support.StoryMarker
import me.rgunny.kachi.e2e.support.TestGoogleAccount
import me.rgunny.kachi.e2e.support.TestKeyword
import me.rgunny.kachi.e2e.support.UserServiceClient
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test

@Order(1)
class BrowserCycleE2ETest : KachiCycleE2ETestBase() {

    @Test
    fun `Chrome으로 가입해 채널과 키워드를 등록하면 새 기사의 요약을 화면에서 읽는다`() {
        val id = UUID.randomUUID().toString()
        val account = TestGoogleAccount(id = id, email = "browser-$id@kachi.e2e", name = "브라우저 사용자")
        cluster.googleOAuth.addAccount(account)
        val marker = StoryMarker.random()
        val keyword = TestKeyword.unique("Browser")
        val chrome = ChromeScript(
            mapOf(
                "URL" to cluster.gateway.baseUrl,
                "EMAIL" to account.email,
                "WEBHOOK_URL" to "${UserServiceClient.SLACK_WEBHOOK_PREFIX}browser",
                "KEYWORD" to keyword.displayName,
                "SUMMARY_TITLE" to SUMMARY_TITLE,
                "SUMMARY_CONTENT" to SUMMARY_CONTENT
            )
        )

        // 1. 가입한 사용자가 화면에서 채널을 연결하고 키워드를 등록한다.
        chrome.run("join")

        // 2. 그 키워드의 기사가 모여 요약되고 연결한 채널로 발송된다.
        cluster.llm.respondSummary(marker, title = SUMMARY_TITLE, content = SUMMARY_CONTENT)
        publishArticles(marker, listOf(keyword), count = MIN_NEW_ARTICLES)
        assertEquals(MIN_NEW_ARTICLES, collectNews())
        val storyId = awaitStoryOf(keyword, MIN_NEW_ARTICLES)
        val requested = kafka.recordsOf(KafkaSupport.TOPIC_NOTIFICATION_REQUESTED, expected = 1, timeout = PIPELINE_TIMEOUT) {
            it.key().startsWith("sum:$storyId:")
        }
        notifications.awaitStatus(requested.single().key(), NotificationStore.STATUS_SENT)

        // 3. 같은 로그인으로 돌아와 받은 요약을 읽는다.
        chrome.run("read")
    }

    private companion object {
        const val SUMMARY_TITLE = "화면에서 읽을 요약"
        const val SUMMARY_CONTENT = "새 기사 세 건을 묶은 내용입니다."
    }
}
