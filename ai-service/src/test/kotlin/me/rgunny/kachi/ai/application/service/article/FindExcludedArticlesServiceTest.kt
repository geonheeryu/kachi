package me.rgunny.kachi.ai.application.service.article

import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.port.inbound.article.model.FindExcludedArticlesQuery
import me.rgunny.kachi.ai.fake.InMemoryStoryStore
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("FindExcludedArticlesService")
class FindExcludedArticlesServiceTest {

    private val now = AiTestFixture.NOW
    private val store = InMemoryStoryStore()
    private val service = FindExcludedArticlesService(store)

    private fun newsId(index: Int): UUID = UUID.fromString("018f0000-0000-7000-8000-00000000040$index")

    private fun putExcluded(index: Int, excludedAt: Instant) {
        store.articles[newsId(index)] = AiTestFixture.storyArticle(newsId = newsId(index), seq = index.toLong())
            .exclude(AiTestFixture.articleExclusion(excludedAt))
    }

    @Test
    @DisplayName("최근에 제외한 순으로 나눠 읽고 마지막 페이지에는 다음 위치가 없다")
    fun readByPage() = runBlocking {
        putExcluded(1, now)
        putExcluded(2, now)
        putExcluded(3, now.minusSeconds(60))

        val first = service.find(FindExcludedArticlesQuery(acknowledged = false, after = null, size = 2))
        val second = service.find(FindExcludedArticlesQuery(acknowledged = false, after = first.next, size = 2))

        assertEquals(listOf(newsId(2), newsId(1)), first.articles.map { it.newsId })
        assertEquals(listOf(newsId(3)), second.articles.map { it.newsId })
        assertNull(second.next)
    }

    @Test
    @DisplayName("한 페이지에 읽을 수 있는 기사는 100건까지다")
    fun limitSize() {
        listOf(0, 101).forEach { size ->
            assertFailsWith<IllegalArgumentException> { FindExcludedArticlesQuery(false, null, size) }
        }
    }
}
