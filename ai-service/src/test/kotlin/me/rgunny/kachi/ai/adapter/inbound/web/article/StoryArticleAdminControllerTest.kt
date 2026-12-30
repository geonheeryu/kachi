package me.rgunny.kachi.ai.adapter.inbound.web.article

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.ai.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.ai.application.exception.StoryArticleNotExcludableException
import me.rgunny.kachi.ai.application.exception.StoryArticleNotExcludedException
import me.rgunny.kachi.ai.application.exception.StoryArticleNotFoundException
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesQuery
import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesResult
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot
import me.rgunny.kachi.ai.application.port.outbound.story.model.ExcludedArticleCursor
import me.rgunny.kachi.ai.config.ApiVersionConfig
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.fake.RecordingFindExcludedArticlesUseCase
import me.rgunny.kachi.ai.fake.RecordingStoryArticleOperations
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.support.JsonBody
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.reactive.ReactiveOAuth2ResourceServerAutoConfiguration
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.test.web.reactive.server.WebTestClient
import tools.jackson.databind.JsonNode

/**
 * 제외 기사 조회와 기사 운영 API의 요청 변환과 오류 응답 규약을 보는 컨트롤러 슬라이스 테스트.
 */
@WebFluxTest(
    controllers = [StoryArticleAdminController::class],
    excludeAutoConfiguration = [ReactiveOAuth2ResourceServerAutoConfiguration::class]
)
@Import(ApiVersionConfig::class, StoryArticleAdminControllerTest.TestBeans::class)
@DisplayName("StoryArticleAdminController")
class StoryArticleAdminControllerTest {

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Autowired
    private lateinit var findUseCase: RecordingFindExcludedArticlesUseCase

    @Autowired
    private lateinit var operations: RecordingStoryArticleOperations

    private val list = "${ApiPaths.V1_ADMIN_AI_STORY_ARTICLES}?status=EXCLUDED"

    @BeforeEach
    fun resetUseCases() {
        // 테스트끼리 공유하는 컨트롤러 슬라이스 컨텍스트의 호출 기록 초기화
        findUseCase.lastQuery = null
        operations.calls.clear()
        operations.failure = null
    }

    private fun get(uri: String, status: HttpStatus): JsonNode {
        return JsonBody.parse(
            webTestClient.get().uri(uri).exchange()
                .expectStatus().isEqualTo(status)
                .expectBody(String::class.java).returnResult().responseBody
        )
    }

    private fun post(uri: String, status: HttpStatus): JsonNode {
        return JsonBody.parse(
            webTestClient.post().uri(uri, AiTestFixture.NEWS_ID).exchange()
                .expectStatus().isEqualTo(status)
                .expectBody(String::class.java).returnResult().responseBody
        )
    }

    @Test
    @DisplayName("제외 기록을 응답으로 옮기고, 받은 nextCursor로 그다음 위치를 요청한다")
    fun findExcluded() {
        val next = ExcludedArticleCursor(excludedAt = AiTestFixture.NOW, newsId = AiTestFixture.NEWS_ID)
        findUseCase.result = FindExcludedArticlesResult(articles = listOf(EXCLUDED), next = next)

        val data = get(list, HttpStatus.OK).get("data")
        get("$list&acknowledged=true&size=5&cursor=${data.get("nextCursor").asString()}", HttpStatus.OK)

        val exclusion = data.get("articles").get(0).get("exclusion")
        assertEquals("INPUT_FAILURE", exclusion.get("reason").asString())
        assertTrue(exclusion.get("acknowledgedAt").isNull)
        assertEquals("LLM_INVALID_RESPONSE", exclusion.get("attempts").get(0).get("failureCode").asString())
        assertEquals(FindExcludedArticlesQuery(acknowledged = true, after = next, size = 5), findUseCase.lastQuery)
    }

    @Test
    @DisplayName("조건을 생략하면 확인하지 않은 기사 20건을 읽는다")
    fun findWithDefaults() {
        get(list, HttpStatus.OK)

        assertEquals(FindExcludedArticlesQuery(acknowledged = false, after = null, size = 20), findUseCase.lastQuery)
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["?status=EXCLUDED&size=0", "?status=EXCLUDED&size=101", "?status=EXCLUDED&cursor=broken", "?status=ACTIVE", ""])
    @DisplayName("범위 밖의 개수, 읽을 수 없는 cursor, 지원하지 않는 상태는 400이다")
    fun rejectInvalidRequest(query: String) {
        val json = get("${ApiPaths.V1_ADMIN_AI_STORY_ARTICLES}$query", HttpStatus.BAD_REQUEST)

        assertEquals(ErrorCode.INVALID_REQUEST.name, json.get("error").get("code").asString())
        assertNull(findUseCase.lastQuery)
    }

    @Test
    @DisplayName("되돌리기, 빼기, 확인을 각각의 유스케이스로 넘기고 바뀐 기사를 응답한다")
    fun operate() {
        val responses = listOf(
            ApiPaths.V1_ADMIN_AI_STORY_ARTICLE_RESTORE,
            ApiPaths.V1_ADMIN_AI_STORY_ARTICLE_EXCLUDE,
            ApiPaths.V1_ADMIN_AI_STORY_ARTICLE_ACKNOWLEDGE
        ).map { post(it, HttpStatus.OK) }

        assertEquals(
            listOf("restore", "exclude", "acknowledge").map { it to AiTestFixture.NEWS_ID },
            operations.calls
        )
        assertTrue(responses.all { it.get("data").get("newsId").asString() == AiTestFixture.NEWS_ID.toString() })
    }

    @Test
    @DisplayName("기사가 없으면 404, 할 수 없는 상태거나 경합에 지면 409로 응답한다")
    fun respondFailures() {
        val newsId = AiTestFixture.NEWS_ID
        val failures = listOf(
            StoryArticleNotFoundException(newsId) to ErrorCode.STORY_ARTICLE_NOT_FOUND,
            StoryArticleNotExcludedException(newsId, AiStoryArticleStatus.ACTIVE) to ErrorCode.STORY_ARTICLE_NOT_EXCLUDED,
            StoryArticleNotExcludableException(newsId, AiStoryArticleStatus.REPEATED) to ErrorCode.STORY_ARTICLE_NOT_EXCLUDABLE,
            StoryRecordConflictException(AiTestFixture.STORY_ID, attempts = 3) to ErrorCode.STORY_CHANGED
        )

        failures.forEach { (failure, errorCode) ->
            operations.failure = failure
            val json = post(ApiPaths.V1_ADMIN_AI_STORY_ARTICLE_RESTORE, errorCode.status)

            assertEquals(errorCode.name, json.get("error").get("code").asString())
        }
    }

    @TestConfiguration
    class TestBeans {

        @Bean
        fun recordingFindExcludedArticlesUseCase() = RecordingFindExcludedArticlesUseCase()

        @Bean
        fun recordingStoryArticleOperations() = RecordingStoryArticleOperations(EXCLUDED)
    }

    private companion object {
        val EXCLUDED = StoryArticleSnapshot.from(AiTestFixture.storyArticle().exclude(AiTestFixture.articleExclusion()))
    }
}
