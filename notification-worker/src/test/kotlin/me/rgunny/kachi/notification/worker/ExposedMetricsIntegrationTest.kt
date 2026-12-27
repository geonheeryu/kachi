package me.rgunny.kachi.notification.worker

import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.notification.application.port.outbound.recipient.RecipientResolverPort
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationCommand
import me.rgunny.kachi.notification.application.service.NotificationSenderRouter
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.worker.support.TestVendorResponse
import me.rgunny.kachi.notification.worker.support.TestVendorServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * worker가 밖을 부른 뒤 `/actuator/prometheus`가 내는 지표의 통합 테스트.
 *
 * vendor와 user-service는 테스트 JVM 안의 [TestVendorServer]가 받는다.
 */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(WorkerTestContainersConfig::class)
class ExposedMetricsIntegrationTest {

    @Autowired
    private lateinit var senderRouter: NotificationSenderRouter

    @Autowired
    private lateinit var recipientResolver: RecipientResolverPort

    @LocalServerPort
    private var port: Int = 0

    @Test
    @DisplayName("HTTP client 지표와 호출한 경로를 내지 않고 채널 호출 시간은 자체 timer의 bucket으로 낸다")
    fun exposeSenderDurationWithoutHttpClientMetrics() {
        vendorServer.respond(
            BINDING_PATH,
            TestVendorResponse(
                statusCode = 200,
                body = """{"success":true,"data":{"channel":"SLACK","status":"ACTIVE","address":"${vendorServer.baseUrl}$SLACK_PATH"},"error":null}""",
            ),
        )
        runBlocking {
            recipientResolver.resolve(RECIPIENT_ID, NotificationChannel.SLACK)
            send(NotificationChannel.SLACK, "${vendorServer.baseUrl}$SLACK_PATH")
            send(NotificationChannel.DISCORD, "${vendorServer.baseUrl}$DISCORD_PATH")
            send(NotificationChannel.TELEGRAM, CHAT_ID)
        }

        val scrape = scrape()

        val calledPaths = setOf(BINDING_PATH, SLACK_PATH, DISCORD_PATH, "/bot$BOT_TOKEN/sendMessage")
        assertEquals(calledPaths, vendorServer.paths.toSet())
        listOf("SLACK", "DISCORD", "TELEGRAM").forEach { channel ->
            val bucket = "kachi_notification_sender_duration_seconds_bucket{channel=\"$channel\",result=\"success\",le=\"5.0\"} 1"
            assertTrue(scrape.contains(bucket), "missing bucket: $bucket")
        }
        assertEquals(emptyList(), scrape.lines().filter { it.contains("http_client_requests") })
        listOf(WEBHOOK_SECRET, BOT_TOKEN, CHAT_ID, RECIPIENT_ID).forEach { secret ->
            assertFalse(scrape.contains(secret), "지표에 $secret 이 있습니다")
        }
    }

    private suspend fun send(channel: NotificationChannel, address: String) {
        senderRouter.route(channel).send(
            SendNotificationCommand(
                notificationId = NotificationId.newId(),
                channel = channel,
                address = address,
                message = "hello",
                idempotencyKey = "idempotency-$channel",
            )
        )
    }

    private fun scrape(): String {
        val request = HttpRequest.newBuilder(URI.create("http://localhost:$port/actuator/prometheus")).build()
        val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        assertEquals(200, response.statusCode())

        return response.body()
    }

    companion object {
        private const val WEBHOOK_SECRET = "webhook-secret-path"
        private const val SLACK_PATH = "/services/slack/$WEBHOOK_SECRET"
        private const val DISCORD_PATH = "/api/webhooks/discord/$WEBHOOK_SECRET"
        private const val BOT_TOKEN = "test-bot-token"
        private const val CHAT_ID = "9876543210"
        private const val RECIPIENT_ID = "0199aaaa-bbbb-7ccc-8ddd-eeeeffff0001"
        private const val BINDING_PATH = "/api/v1/internal/users/$RECIPIENT_ID/channel-bindings/SLACK"
        private val vendorServer = TestVendorServer()

        @JvmStatic
        @DynamicPropertySource
        fun stubUrls(registry: DynamicPropertyRegistry) {
            registry.add("kachi.notification.recipient.user-service.base-url") { vendorServer.baseUrl }
            registry.add("kachi.notification.recipient.user-service.token") { "test-service-token" }
            registry.add("kachi.notification.sender.telegram.base-url") { vendorServer.baseUrl }
            registry.add("kachi.notification.sender.telegram.bot-token") { BOT_TOKEN }
        }

        @JvmStatic
        @AfterAll
        fun closeStub() {
            vendorServer.close()
        }
    }
}
