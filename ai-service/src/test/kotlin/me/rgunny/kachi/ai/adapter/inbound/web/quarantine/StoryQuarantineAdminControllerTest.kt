package me.rgunny.kachi.ai.adapter.inbound.web.quarantine

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.ai.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.ai.application.exception.AiStoryQuarantineErrorCode
import me.rgunny.kachi.ai.application.exception.StoryQuarantineNotFoundException
import me.rgunny.kachi.ai.application.exception.StoryQuarantineNotReleasableException
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantinesQuery
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantinesResult
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.StoryQuarantineDetail
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.StoryQuarantineSnapshot
import me.rgunny.kachi.ai.application.port.outbound.quarantine.model.StoryQuarantineCursor
import me.rgunny.kachi.ai.config.ApiVersionConfig
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.fake.RecordingFindStoryQuarantineDetailUseCase
import me.rgunny.kachi.ai.fake.RecordingFindStoryQuarantinesUseCase
import me.rgunny.kachi.ai.fake.RecordingReleaseStoryQuarantineUseCase
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.support.JsonBody
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.reactive.ReactiveOAuth2ResourceServerAutoConfiguration
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.web.reactive.server.WebTestClient
import tools.jackson.databind.JsonNode

/**
 * story 격리 조회·해제 API의 요청 변환과 오류 응답 규약을 보는 컨트롤러 슬라이스 테스트.
 */
@WebFluxTest(
    controllers = [StoryQuarantineAdminController::class],
    excludeAutoConfiguration = [ReactiveOAuth2ResourceServerAutoConfiguration::class]
)
@Import(ApiVersionConfig::class, StoryQuarantineAdminControllerTest.TestBeans::class)
@DisplayName("StoryQuarantineAdminController")
class StoryQuarantineAdminControllerTest {

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Autowired
    private lateinit var findUseCase: RecordingFindStoryQuarantinesUseCase

    @Autowired
    private lateinit var detailUseCase: RecordingFindStoryQuarantineDetailUseCase

    @Autowired
    private lateinit var releaseUseCase: RecordingReleaseStoryQuarantineUseCase

    @BeforeEach
    fun resetUseCases() {
        // 테스트끼리 공유하는 컨트롤러 슬라이스 컨텍스트의 호출 기록 초기화
        findUseCase.lastQuery = null
        detailUseCase.detail = null
        releaseUseCase.invokeCount = 0
        releaseUseCase.lastCommand = null
        releaseUseCase.failure = null
    }

    @Test
    @DisplayName("격리 기록 한 페이지를 응답으로 옮기고, 받은 nextCursor로 그다음 위치를 요청한다")
    fun findQuarantines() {
        val quarantine = AiTestFixture.storyQuarantine()
        val next = StoryQuarantineCursor(quarantinedAt = quarantine.quarantinedAt, quarantineId = quarantine.id)
        findUseCase.result = FindStoryQuarantinesResult(listOf(StoryQuarantineSnapshot.from(quarantine)), next)

        val data = get(ApiPaths.V1_ADMIN_AI_STORY_QUARANTINES).get("data")
        val first = findUseCase.lastQuery
        val cursor = data.get("nextCursor").asString()
        get("${ApiPaths.V1_ADMIN_AI_STORY_QUARANTINES}?status=RELEASED&size=5&cursor=$cursor")

        val row = data.get("quarantines").get(0)
        assertEquals(AiTestFixture.STORY_ID.value.toString(), row.get("storyId").asString())
        assertEquals("REPEATED_INPUT_FAILURE", row.get("reason").asString())
        assertEquals(AiTestFixture.NEWS_ID.toString(), row.get("articleNewsId").asString())
        assertEquals(FindStoryQuarantinesQuery(StoryQuarantineStatus.QUARANTINED, after = null, size = 20), first)
        assertEquals(FindStoryQuarantinesQuery(StoryQuarantineStatus.RELEASED, after = next, size = 5), findUseCase.lastQuery)
    }

    @Test
    @DisplayName("상세에 모델별 시도와 원인 기사, 요약을 기다리는 기사를 싣는다")
    fun findDetail() {
        val article = StoryArticleSnapshot.from(AiTestFixture.storyArticle())
        detailUseCase.detail = StoryQuarantineDetail(
            quarantine = StoryQuarantineSnapshot.from(AiTestFixture.storyQuarantine()),
            attempts = listOf(AiTestFixture.llmAttempt()),
            article = article,
            excludedArticles = emptyList(),
            pendingCount = 1,
            pendingArticles = listOf(article)
        )

        val data = get("${ApiPaths.V1_ADMIN_AI_STORY_QUARANTINES}/${AiTestFixture.STORY_ID.value}").get("data")

        assertEquals("응답 앞부분", data.get("attempts").get(0).get("responseExcerpt").asString())
        assertEquals("NVIDIA news", data.get("article").get("title").asString())
        assertEquals(1, data.get("pendingArticles").size())
    }

    @Test
    @DisplayName("격리한 적이 없는 story의 상세는 404다")
    fun findMissingDetail() {
        webTestClient.get()
            .uri(ApiPaths.V1_ADMIN_AI_STORY_QUARANTINE, AiTestFixture.STORY_ID.value)
            .exchange()
            .expectStatus().isNotFound
    }

    private fun get(uri: String): JsonNode {
        return JsonBody.parse(
            webTestClient.get().uri(uri).exchange()
                .expectStatus().isOk
                .expectBody(String::class.java).returnResult().responseBody
        )
    }

    @Test
    @DisplayName("격리를 해제하면 해제된 기록을 응답한다")
    fun releaseQuarantine() {
        val body = webTestClient.post()
            .uri(ApiPaths.V1_ADMIN_AI_STORY_QUARANTINE_RELEASE, AiTestFixture.STORY_ID.value)
            .exchange()
            .expectStatus().isOk
            .expectBody(String::class.java)
            .returnResult()
            .responseBody

        val json = JsonBody.parse(body)
        assertTrue(json.get("success").asBoolean())
        assertEquals(StoryQuarantineStatus.RELEASED.name, json.get("data").get("status").asString())
        assertEquals(AiTestFixture.STORY_ID, requireNotNull(releaseUseCase.lastCommand).storyId)
    }

    @Test
    @DisplayName("해제 대상 기록이 없으면 404와 story 격리 코드로 응답한다")
    fun releaseMissingQuarantine() {
        releaseUseCase.failure = StoryQuarantineNotFoundException(AiTestFixture.STORY_ID)

        assertFailureResponse(
            errorCode = ErrorCode.STORY_QUARANTINE_NOT_FOUND,
            applicationCode = AiStoryQuarantineErrorCode.STORY_QUARANTINE_NOT_FOUND
        )
    }

    @Test
    @DisplayName("격리 상태가 아니면 409와 story 격리 코드로 응답한다")
    fun releaseNotQuarantinedStory() {
        releaseUseCase.failure = StoryQuarantineNotReleasableException(
            storyId = AiTestFixture.STORY_ID,
            status = StoryQuarantineStatus.RELEASED
        )

        assertFailureResponse(
            errorCode = ErrorCode.STORY_QUARANTINE_NOT_RELEASABLE,
            applicationCode = AiStoryQuarantineErrorCode.STORY_QUARANTINE_NOT_RELEASABLE
        )
    }

    private fun assertFailureResponse(errorCode: ErrorCode, applicationCode: AiStoryQuarantineErrorCode) {
        val body = webTestClient.post()
            .uri(ApiPaths.V1_ADMIN_AI_STORY_QUARANTINE_RELEASE, AiTestFixture.STORY_ID.value)
            .exchange()
            .expectStatus().isEqualTo(errorCode.status)
            .expectBody(String::class.java)
            .returnResult()
            .responseBody

        val json = JsonBody.parse(body)
        assertEquals(false, json.get("success").asBoolean())
        assertEquals(errorCode.name, json.get("error").get("code").asString())
        assertTrue(
            json.get("error").get("message").asString()
                .startsWith("${applicationCode.code} ${applicationCode.message}: storyId=${AiTestFixture.STORY_ID.value}")
        )
    }

    @TestConfiguration
    class TestBeans {

        @Bean
        fun recordingFindStoryQuarantinesUseCase() = RecordingFindStoryQuarantinesUseCase()

        @Bean
        fun recordingFindStoryQuarantineDetailUseCase() = RecordingFindStoryQuarantineDetailUseCase()

        @Bean
        fun recordingReleaseStoryQuarantineUseCase() = RecordingReleaseStoryQuarantineUseCase()
    }
}
