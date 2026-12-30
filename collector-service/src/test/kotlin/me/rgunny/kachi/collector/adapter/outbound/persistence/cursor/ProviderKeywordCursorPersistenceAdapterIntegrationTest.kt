package me.rgunny.kachi.collector.adapter.outbound.persistence.cursor

import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import org.bson.Document
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import kotlin.test.assertEquals
import kotlin.test.assertNull

@DisplayName("ProviderKeywordCursorPersistenceAdapter 통합 테스트")
class ProviderKeywordCursorPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var adapter: ProviderKeywordCursorPersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(ProviderKeywordCursorMongoDocument::class.java).all().block()
    }

    @Test
    @DisplayName("cursor가 없으면 null을 돌려준다")
    fun returnNullWhenNoCursor() = runBlocking {
        assertNull(adapter.find(NewsSource.GOOGLE))
    }

    @Test
    @DisplayName("cursor가 없으면 저장이 cursor를 만든다")
    fun createCursor() = runBlocking {
        adapter.save(NewsSource.GOOGLE, CollectedKeyword.of("삼성전자"))

        assertEquals(CollectedKeyword.of("삼성전자"), adapter.find(NewsSource.GOOGLE))
    }

    @Test
    @DisplayName("다시 저장하면 cursor를 바꾼다")
    fun replaceCursor() = runBlocking {
        adapter.save(NewsSource.GOOGLE, CollectedKeyword.of("삼성전자"))

        adapter.save(NewsSource.GOOGLE, CollectedKeyword.of("LG전자"))

        assertEquals(CollectedKeyword.of("LG전자"), adapter.find(NewsSource.GOOGLE))
    }

    @Test
    @DisplayName("cursor는 provider마다 따로 둔다")
    fun keepCursorsPerSource() = runBlocking {
        adapter.save(NewsSource.GOOGLE, CollectedKeyword.of("삼성전자"))
        adapter.save(NewsSource.NAVER, CollectedKeyword.of("LG전자"))

        assertEquals(CollectedKeyword.of("삼성전자"), adapter.find(NewsSource.GOOGLE))
        assertEquals(CollectedKeyword.of("LG전자"), adapter.find(NewsSource.NAVER))
        assertNull(adapter.find(NewsSource.FINNHUB))
    }

    @Test
    @DisplayName("같은 provider를 여러 번 저장해도 document는 하나다")
    fun keepOneDocumentPerSource() = runBlocking {
        adapter.save(NewsSource.GOOGLE, CollectedKeyword.of("삼성전자"))
        adapter.save(NewsSource.GOOGLE, CollectedKeyword.of("LG전자"))
        adapter.save(NewsSource.GOOGLE, CollectedKeyword.of("SK하이닉스"))

        val documents = mongoTemplate.findAll(Document::class.java, COLLECTION)
            .collectList()
            .awaitSingle()

        assertEquals(1, documents.size)
        assertEquals("SK하이닉스", documents.single()["keyword"])
    }

    private companion object {
        const val COLLECTION = "provider_keyword_cursors"
    }
}
