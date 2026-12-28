package me.rgunny.kachi.collector.application.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.application.exception.NewsProviderErrorCode
import me.rgunny.kachi.collector.application.exception.NewsProviderException
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectNewsCommand
import me.rgunny.kachi.collector.application.port.outbound.news.model.CollectedArticle
import me.rgunny.kachi.collector.application.port.outbound.collection.CollectionRunPersistencePort
import me.rgunny.kachi.collector.application.port.outbound.keyword.KeywordReaderPort
import me.rgunny.kachi.collector.application.port.outbound.news.NewsPersistencePort
import me.rgunny.kachi.collector.application.port.outbound.news.NewsProviderPort
import me.rgunny.kachi.collector.application.port.outbound.news.model.SaveNewsResult
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.fake.FakeCollectorOutboxEventSerializer
import me.rgunny.kachi.collector.fake.FakeNewsExcerptPort
import me.rgunny.kachi.collector.fake.FakeProviderKeywordCursorPersistencePort
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.CollectionRun
import me.rgunny.kachi.collector.domain.CollectionRunId
import me.rgunny.kachi.collector.domain.CollectionRunStatus
import me.rgunny.kachi.collector.domain.News
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.NewsUrl
import me.rgunny.kachi.collector.domain.ProviderFailureReason
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

@DisplayName("CollectNewsService")
class CollectNewsServiceTest {
    private val clock = CollectorTestFixture.CLOCK
    private val keyword = CollectedKeyword.of("NVIDIA")
    private val keywordReader = FakeKeywordReaderPort()
    private val newsExcerpt = FakeNewsExcerptPort()
    private val keywordCursor = FakeProviderKeywordCursorPersistencePort()
    private val newsPersistence = FakeNewsPersistencePort()
    private val collectionRunPersistence = FakeCollectionRunPersistencePort()

    @Nested
    @DisplayName("collect()")
    inner class Collect {
        @Test
        @DisplayName("뉴스를 수집하고 CollectionRun을 성공 상태로 완료한다")
        fun collectNewsSuccessfully() = runBlocking {
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(
                    article(NewsSource.GOOGLE, "NVIDIA 실적 발표", "https://kachi.com/news/1"),
                    article(NewsSource.GOOGLE, "NVIDIA 신제품 공개", "https://kachi.com/news/2")
                )
            )
            val service = serviceOf(googleProvider)

            val result = service.collect(CollectNewsCommand(keywords = listOf(keyword)))

            assertEquals(CollectionRunStatus.SUCCEEDED, result.status)
            assertEquals(1, result.requestedKeywords)
            assertEquals(2, result.collectedCount)
            assertEquals(0, result.duplicateCount)
            assertEquals(0, result.failureCount)
            assertEquals(2, newsPersistence.savedNews.size)
            assertEquals(2, collectionRunPersistence.savedRuns.size)
        }

        @Test
        @DisplayName("command에 키워드가 없으면 KeywordReaderPort에서 활성 키워드를 읽는다")
        fun readKeywordsWhenCommandKeywordsAreEmpty() = runBlocking {
            keywordReader.keywords = listOf(keyword)
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(article(NewsSource.GOOGLE, "NVIDIA 뉴스", "https://kachi.com/news/1"))
            )
            val service = serviceOf(googleProvider)

            val result = service.collect(CollectNewsCommand(keywords = emptyList()))

            assertEquals(CollectionRunStatus.SUCCEEDED, result.status)
            assertEquals(1, result.requestedKeywords)
            assertEquals(1, keywordReader.readCount)
        }

        @Test
        @DisplayName("수집 source가 지정되면 해당 provider만 호출한다")
        fun collectOnlyRequestedSources() = runBlocking {
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(article(NewsSource.GOOGLE, "Google 뉴스", "https://kachi.com/news/1"))
            )
            val naverProvider = FakeNewsProviderPort(
                source = NewsSource.NAVER,
                articles = listOf(article(NewsSource.NAVER, "Naver 뉴스", "https://kachi.com/news/2"))
            )
            val service = serviceOf(googleProvider, naverProvider)

            val result = service.collect(
                CollectNewsCommand(
                    keywords = listOf(keyword),
                    sources = setOf(NewsSource.GOOGLE)
                )
            )

            assertEquals(CollectionRunStatus.SUCCEEDED, result.status)
            assertEquals(1, result.collectedCount)
            assertEquals(1, googleProvider.collectCount)
            assertEquals(0, naverProvider.collectCount)
        }

        @Test
        @DisplayName("일부 provider가 실패하면 CollectionRun을 부분 실패 상태로 완료한다")
        fun completeAsPartiallyFailedWhenSomeProviderFails() = runBlocking {
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(article(NewsSource.GOOGLE, "Google 뉴스", "https://kachi.com/news/1"))
            )
            val naverProvider = FakeNewsProviderPort(
                source = NewsSource.NAVER,
                failure = IllegalStateException("timeout")
            )
            val service = serviceOf(googleProvider, naverProvider)

            val result = service.collect(CollectNewsCommand(keywords = listOf(keyword)))

            assertEquals(CollectionRunStatus.PARTIALLY_FAILED, result.status)
            assertEquals(1, result.collectedCount)
            assertEquals(1, result.failureCount)
            assertEquals("timeout", result.failureReason)
            assertEquals(
                ProviderFailureReason.UNKNOWN,
                collectionRunPersistence.savedRuns.last().providerResults.last().failureReason
            )
        }

        @Test
        @DisplayName("수집이 취소되면 취소를 그대로 던지고 남은 provider를 부르지 않는다")
        fun propagateCancellation() {
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                failure = CancellationException("shutdown")
            )
            val naverProvider = FakeNewsProviderPort(source = NewsSource.NAVER)
            val service = serviceOf(googleProvider, naverProvider)

            assertFailsWith<CancellationException> {
                runBlocking { service.collect(CollectNewsCommand(keywords = listOf(keyword))) }
            }

            assertEquals(0, naverProvider.collectCount)
            assertEquals(listOf(CollectionRunStatus.RUNNING), collectionRunPersistence.savedRuns.map { it.status })
        }

        @Test
        @DisplayName("provider가 사유를 분류해 던지면 그 사유를 수집 실행에 남긴다")
        fun recordClassifiedFailureReason() = runBlocking {
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                failure = NewsProviderException(
                    source = NewsSource.GOOGLE,
                    errorCode = NewsProviderErrorCode.RATE_LIMITED,
                    detail = "429 Too Many Requests"
                )
            )
            val service = serviceOf(googleProvider)

            val result = service.collect(CollectNewsCommand(keywords = listOf(keyword)))

            val providerResult = collectionRunPersistence.savedRuns.last().providerResults.single()
            assertEquals(CollectionRunStatus.FAILED, result.status)
            assertEquals(ProviderFailureReason.RATE_LIMITED, providerResult.failureReason)
            assertEquals(
                "NEWS_PROVIDER_RATE_LIMITED news provider rejected the request by rate limit: 429 Too Many Requests",
                providerResult.failureMessage
            )
        }

        @Test
        @DisplayName("이미 저장된 URL은 중복으로 집계하고 저장하지 않는다")
        fun skipExistingUrlHash() = runBlocking {
            val existingUrlHash = NewsUrl.of("https://kachi.com/news/1").hash
            newsPersistence.existingNewsKeys = mutableSetOf(NewsSource.GOOGLE to existingUrlHash)
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(article(NewsSource.GOOGLE, "NVIDIA 뉴스", "https://kachi.com/news/1"))
            )
            val service = serviceOf(googleProvider)

            val result = service.collect(CollectNewsCommand(keywords = listOf(keyword)))

            assertEquals(CollectionRunStatus.SUCCEEDED, result.status)
            assertEquals(0, result.collectedCount)
            assertEquals(1, result.duplicateCount)
            assertEquals(0, newsPersistence.savedNews.size)
        }

        @Test
        @DisplayName("다른 source의 같은 URL은 기존 중복으로 보지 않는다")
        fun saveSameUrlWhenSourceIsDifferent() = runBlocking {
            val urlHash = NewsUrl.of("https://kachi.com/news/1").hash
            newsPersistence.existingNewsKeys = mutableSetOf(NewsSource.NAVER to urlHash)
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(article(NewsSource.GOOGLE, "NVIDIA 뉴스", "https://kachi.com/news/1"))
            )
            val service = serviceOf(googleProvider)

            val result = service.collect(CollectNewsCommand(keywords = listOf(keyword)))

            assertEquals(CollectionRunStatus.SUCCEEDED, result.status)
            assertEquals(1, result.collectedCount)
            assertEquals(0, result.duplicateCount)
            assertEquals(1, newsPersistence.savedNews.size)
        }

        @Test
        @DisplayName("같은 batch 안에서 같은 URL이 여러 키워드에 매칭되면 하나만 저장하고 중복으로 집계한다")
        fun countBatchDuplicateUrlAsDuplicate() = runBlocking {
            val aiKeyword = CollectedKeyword.of("AI 반도체")
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(article(NewsSource.GOOGLE, "NVIDIA AI 반도체 뉴스", "https://kachi.com/news/1"))
            )
            val service = serviceOf(googleProvider)

            val result = service.collect(CollectNewsCommand(keywords = listOf(keyword, aiKeyword)))

            assertEquals(CollectionRunStatus.SUCCEEDED, result.status)
            assertEquals(1, result.collectedCount)
            assertEquals(1, result.duplicateCount)
            assertEquals(1, newsPersistence.savedNews.size)
            assertEquals(listOf(keyword, aiKeyword), newsPersistence.savedNews.first().matchedKeywords)
        }

        @Test
        @DisplayName("발행 뒤 정확히 48시간인 기사는 저장하고 48시간 1초인 기사는 저장하지 않는다")
        fun saveOnlyArticlesWithinMaxAge() = runBlocking {
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(
                    article(NewsSource.GOOGLE, "48시간 전 뉴스", "https://kachi.com/news/1", publishedAt = hoursAgo(48)),
                    article(
                        NewsSource.GOOGLE,
                        "48시간 1초 전 뉴스",
                        "https://kachi.com/news/2",
                        publishedAt = hoursAgo(48).minusSeconds(1)
                    )
                )
            )
            val service = serviceOf(googleProvider)

            val result = service.collect(CollectNewsCommand(keywords = listOf(keyword)))

            assertEquals(CollectionRunStatus.SUCCEEDED, result.status)
            assertEquals(1, result.collectedCount)
            assertEquals(0, result.duplicateCount)
            assertEquals(listOf("https://kachi.com/news/1"), newsPersistence.savedNews.map { it.url.value })
        }

        @Test
        @DisplayName("발행 뒤 maxAge를 넘긴 기사는 기존 URL 조회와 저장에 넘기지 않는다")
        fun excludeArticlesOverMaxAgeBeforeLookupAndSave() = runBlocking {
            val excludedUrlHash = NewsUrl.of("https://kachi.com/news/2").hash
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(
                    article(NewsSource.GOOGLE, "최근 뉴스", "https://kachi.com/news/1"),
                    article(NewsSource.GOOGLE, "오래된 뉴스", "https://kachi.com/news/2", publishedAt = hoursAgo(49))
                )
            )
            val service = serviceOf(googleProvider)

            service.collect(CollectNewsCommand(keywords = listOf(keyword)))

            val lookedUpUrlHashes = newsPersistence.lookedUpUrlHashes.single()
            assertEquals(setOf(NewsUrl.of("https://kachi.com/news/1").hash), lookedUpUrlHashes)
            assertFalse(newsPersistence.saveRequests.any { it.urlHash == excludedUrlHash })
            assertEquals(1, newsPersistence.saveRequests.size)
        }

        @Test
        @DisplayName("제외한 기사는 조회한 수에만 들어가고 저장한 수와 중복한 수에는 들어가지 않는다")
        fun countExcludedOnlyAsFetched() = runBlocking {
            newsPersistence.existingNewsKeys = mutableSetOf(NewsSource.GOOGLE to NewsUrl.of("https://kachi.com/news/3").hash)
            val googleProvider = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(
                    article(NewsSource.GOOGLE, "받는 뉴스", "https://kachi.com/news/1"),
                    article(NewsSource.GOOGLE, "제외 뉴스 1", "https://kachi.com/news/2", publishedAt = hoursAgo(49)),
                    article(NewsSource.GOOGLE, "기존 뉴스", "https://kachi.com/news/3"),
                    article(NewsSource.GOOGLE, "같은 URL 뉴스", "https://kachi.com/news/4"),
                    article(NewsSource.GOOGLE, "같은 URL 뉴스", "https://kachi.com/news/4"),
                    article(NewsSource.GOOGLE, "제외 뉴스 2", "https://kachi.com/news/5", publishedAt = hoursAgo(72))
                )
            )
            val service = serviceOf(googleProvider)

            service.collect(CollectNewsCommand(keywords = listOf(keyword)))

            val providerResult = collectionRunPersistence.savedRuns.last().providerResults.single()
            assertEquals(6, providerResult.fetchedCount)
            assertEquals(2, providerResult.savedCount)
            assertEquals(2, providerResult.duplicateCount)
            assertEquals(
                listOf("https://kachi.com/news/1", "https://kachi.com/news/4"),
                newsPersistence.savedNews.map { it.url.value }
            )
        }

        @Test
        @DisplayName("발췌문을 주지 않는 provider의 새 기사는 제목으로 찾은 발췌문으로 저장한다")
        fun fillExcerptOfNewArticle() = runBlocking {
            newsExcerpt.excerpts["NVIDIA 실적 발표"] = "매출이 처음으로 천억 달러를 넘었다"
            newsPersistence.existingNewsKeys += NewsSource.GOOGLE to NewsUrl.of("https://kachi.com/news/3").hash
            val google = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(
                    article(NewsSource.GOOGLE, "NVIDIA 실적 발표", "https://kachi.com/news/1"),
                    article(NewsSource.GOOGLE, "NVIDIA 신제품 공개", "https://kachi.com/news/2"),
                    article(NewsSource.GOOGLE, "NVIDIA 주가 상승", "https://kachi.com/news/3")
                ),
                providesExcerpt = false
            )

            serviceOf(google).collect(CollectNewsCommand(keywords = listOf(keyword)))

            assertEquals(
                listOf("매출이 처음으로 천억 달러를 넘었다", "NVIDIA 신제품 공개 발췌문"),
                newsPersistence.savedNews.map { it.excerpt.value }
            )
            assertEquals(listOf("NVIDIA 실적 발표", "NVIDIA 신제품 공개"), newsExcerpt.requestedTitles)
        }

        @Test
        @DisplayName("발췌문을 주는 provider의 기사는 발췌문을 찾지 않는다")
        fun keepExcerptOfProvider() = runBlocking {
            val naver = FakeNewsProviderPort(
                source = NewsSource.NAVER,
                articles = listOf(article(NewsSource.NAVER, "NVIDIA 실적 발표", "https://kachi.com/news/1"))
            )

            serviceOf(naver).collect(CollectNewsCommand(keywords = listOf(keyword)))

            assertEquals(emptyList(), newsExcerpt.requestedTitles)
        }

        @Test
        @DisplayName("발췌문 조회가 실패하면 그 실행에서는 더 찾지 않고 받은 발췌문으로 저장한다")
        fun saveWithoutFillingAfterLookupFailure() = runBlocking {
            newsExcerpt.failure = NewsProviderException(NewsSource.NAVER, NewsProviderErrorCode.RATE_LIMITED)
            val google = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(
                    article(NewsSource.GOOGLE, "NVIDIA 실적 발표", "https://kachi.com/news/1"),
                    article(NewsSource.GOOGLE, "NVIDIA 신제품 공개", "https://kachi.com/news/2")
                ),
                providesExcerpt = false
            )

            val result = serviceOf(google).collect(CollectNewsCommand(keywords = listOf(keyword)))

            assertEquals(CollectionRunStatus.SUCCEEDED, result.status)
            assertEquals(
                listOf("NVIDIA 실적 발표 발췌문", "NVIDIA 신제품 공개 발췌문"),
                newsPersistence.savedNews.map { it.excerpt.value }
            )
            assertEquals(1, newsExcerpt.requestedTitles.size)
        }

        @Test
        @DisplayName("키워드 40개를 한 실행에 31개까지 부르고 다음 실행은 남은 키워드부터 부른다")
        fun rotateKeywordsWithinRequestLimit() = runBlocking {
            val names = List(40) { "키워드%02d".format(it) }
            keywordReader.keywords = names.shuffled(Random(307)).map { CollectedKeyword.of(it) }
            val naver = FakeNewsProviderPort(source = NewsSource.NAVER, maxRequestsPerRun = 31)
            val service = serviceOf(naver)

            service.collect(CollectNewsCommand(keywords = emptyList()))
            assertEquals(names.take(31), naver.collectedKeywords)

            naver.collectedKeywords.clear()
            service.collect(CollectNewsCommand(keywords = emptyList()))
            assertEquals(names.drop(31) + names.take(22), naver.collectedKeywords)
        }

        @Test
        @DisplayName("같은 provider의 요청을 발췌문 조회가 먼저 쓰고 키워드 검색이 나머지를 쓴다")
        fun useRequestsForExcerptsFirst() = runBlocking {
            keywordReader.keywords = listOf("이란", "쿠바", "TESLA").map { CollectedKeyword.of(it) }
            val naver = FakeNewsProviderPort(source = NewsSource.NAVER, maxRequestsPerRun = 3)
            val google = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(
                    article(NewsSource.GOOGLE, "NVIDIA 실적 발표", "https://kachi.com/news/1"),
                    article(NewsSource.GOOGLE, "NVIDIA 신제품 공개", "https://kachi.com/news/2")
                ),
                providesExcerpt = false
            )

            serviceOf(naver, google).collect(CollectNewsCommand(keywords = emptyList()))

            assertEquals(2, newsExcerpt.requestedTitles.size)
            assertEquals(listOf("TESLA"), naver.collectedKeywords)
            assertEquals(CollectedKeyword.of("이란"), keywordCursor.cursors[NewsSource.NAVER])
        }

        @Test
        @DisplayName("요청이 모자라면 남은 기사는 받은 발췌문으로 저장한다")
        fun saveWithoutFillingBeyondRequestLimit() = runBlocking {
            newsExcerpt.excerpts["NVIDIA 실적 발표"] = "매출이 처음으로 천억 달러를 넘었다"
            newsExcerpt.excerpts["NVIDIA 신제품 공개"] = "새 GPU를 공개했다"
            val naver = FakeNewsProviderPort(source = NewsSource.NAVER, maxRequestsPerRun = 1)
            val google = FakeNewsProviderPort(
                source = NewsSource.GOOGLE,
                articles = listOf(
                    article(NewsSource.GOOGLE, "NVIDIA 실적 발표", "https://kachi.com/news/1"),
                    article(NewsSource.GOOGLE, "NVIDIA 신제품 공개", "https://kachi.com/news/2")
                ),
                providesExcerpt = false
            )

            serviceOf(naver, google).collect(CollectNewsCommand(keywords = listOf(keyword)))

            assertEquals(
                listOf("매출이 처음으로 천억 달러를 넘었다", "NVIDIA 신제품 공개 발췌문"),
                newsPersistence.savedNews.map { it.excerpt.value }
            )
        }

        @Test
        @DisplayName("키워드를 지정한 수집은 cursor를 읽지도 바꾸지도 않는다")
        fun keepCursorWhenKeywordsAreGiven() = runBlocking {
            keywordCursor.cursors[NewsSource.NAVER] = CollectedKeyword.of("쿠바")
            val naver = FakeNewsProviderPort(source = NewsSource.NAVER, maxRequestsPerRun = 1)

            serviceOf(naver).collect(
                CollectNewsCommand(keywords = listOf("이란", "TESLA").map { CollectedKeyword.of(it) })
            )

            assertEquals(listOf("이란"), naver.collectedKeywords)
            assertEquals(CollectedKeyword.of("쿠바"), keywordCursor.cursors[NewsSource.NAVER])
        }

        @Test
        @DisplayName("키워드 검색이 실패하면 cursor를 바꾸지 않는다")
        fun keepCursorWhenSearchFails() = runBlocking {
            keywordReader.keywords = listOf("이란", "쿠바").map { CollectedKeyword.of(it) }
            keywordCursor.cursors[NewsSource.NAVER] = CollectedKeyword.of("쿠바")
            val naver = FakeNewsProviderPort(
                source = NewsSource.NAVER,
                failure = IllegalStateException("검색 실패"),
                maxRequestsPerRun = 1
            )

            val result = serviceOf(naver).collect(CollectNewsCommand(keywords = emptyList()))

            assertEquals(CollectionRunStatus.FAILED, result.status)
            assertEquals(listOf("쿠바"), naver.collectedKeywords)
            assertEquals(CollectedKeyword.of("쿠바"), keywordCursor.cursors[NewsSource.NAVER])
        }

        @Test
        @DisplayName("cursor를 읽고 쓰지 못해도 처음 키워드부터 수집한다")
        fun collectWithoutCursor() = runBlocking {
            keywordReader.keywords = listOf("이란", "쿠바").map { CollectedKeyword.of(it) }
            keywordCursor.failure = IllegalStateException("저장소 장애")
            val naver = FakeNewsProviderPort(source = NewsSource.NAVER, maxRequestsPerRun = 1)

            val result = serviceOf(naver).collect(CollectNewsCommand(keywords = emptyList()))

            assertEquals(CollectionRunStatus.SUCCEEDED, result.status)
            assertEquals(listOf("이란"), naver.collectedKeywords)
        }
    }

    private fun serviceOf(vararg providers: NewsProviderPort): CollectNewsService {
        return CollectNewsService(
            keywordReaderPort = keywordReader,
            newsProviderPorts = providers.toList(),
            newsExcerptPort = newsExcerpt,
            keywordRotation = ProviderKeywordRotation(keywordCursor),
            newsPersistencePort = newsPersistence,
            collectionRunPersistencePort = collectionRunPersistence,
            eventSerializer = FakeCollectorOutboxEventSerializer(),
            policy = CollectNewsPolicy(maxAge = MAX_AGE),
            clock = clock
        )
    }

    private fun article(
        source: NewsSource,
        title: String,
        url: String,
        publishedAt: Instant = CollectorTestFixture.NOW
    ): CollectedArticle {
        return CollectedArticle(
            source = source,
            title = title,
            excerpt = "$title 발췌문",
            url = url,
            language = "ko",
            publishedAt = publishedAt
        )
    }

    private fun hoursAgo(hours: Long): Instant {
        return CollectorTestFixture.NOW.minus(Duration.ofHours(hours))
    }

    private class FakeKeywordReaderPort : KeywordReaderPort {
        var keywords: List<CollectedKeyword> = emptyList()
        var readCount: Int = 0

        override suspend fun findActiveKeywords(): List<CollectedKeyword> {
            readCount += 1
            return keywords
        }
    }

    private class FakeNewsProviderPort(
        override val source: NewsSource,
        private val articles: List<CollectedArticle> = emptyList(),
        private val failure: RuntimeException? = null,
        override val providesExcerpt: Boolean = true,
        override val maxRequestsPerRun: Int? = null
    ) : NewsProviderPort {
        var collectCount: Int = 0
        val collectedKeywords: MutableList<String> = mutableListOf()

        override suspend fun collect(keyword: CollectedKeyword): List<CollectedArticle> {
            collectCount += 1
            collectedKeywords += keyword.value
            failure?.let { throw it }
            return articles
        }
    }

    private class FakeNewsPersistencePort : NewsPersistencePort {
        var existingNewsKeys: MutableSet<Pair<NewsSource, String>> = mutableSetOf()
        val savedNews: MutableList<News> = mutableListOf()
        val lookedUpUrlHashes: MutableList<Set<String>> = mutableListOf()
        val saveRequests: MutableList<News> = mutableListOf()

        override suspend fun findExistingUrlHashes(source: NewsSource, urlHashes: Set<String>): Set<String> {
            lookedUpUrlHashes.add(urlHashes)
            return existingNewsKeys
                .filter { (existingSource, existingUrlHash) ->
                    existingSource == source && existingUrlHash in urlHashes
                }
                .map { it.second }
                .toSet()
        }

        val savedOutboxes: MutableList<CollectorOutbox> = mutableListOf()

        override suspend fun save(news: News, outbox: CollectorOutbox): SaveNewsResult {
            saveRequests.add(news)
            val newsKey = news.source to news.urlHash
            if (newsKey in existingNewsKeys) {
                return SaveNewsResult.DUPLICATED
            }

            existingNewsKeys.add(newsKey)
            savedNews.add(news)
            savedOutboxes.add(outbox)
            return SaveNewsResult.SAVED
        }
    }

    private class FakeCollectionRunPersistencePort : CollectionRunPersistencePort {
        val savedRuns: MutableList<CollectionRun> = mutableListOf()

        override suspend fun findById(id: CollectionRunId): CollectionRun? {
            return savedRuns.firstOrNull { it.id == id }
        }

        override suspend fun save(collectionRun: CollectionRun): CollectionRun {
            savedRuns.add(collectionRun)
            return collectionRun
        }
    }

    private companion object {
        val MAX_AGE: Duration = Duration.ofHours(48)
    }
}
