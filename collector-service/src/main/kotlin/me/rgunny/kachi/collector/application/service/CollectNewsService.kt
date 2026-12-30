package me.rgunny.kachi.collector.application.service

import me.rgunny.kachi.collector.application.exception.NewsProviderException
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectNewsCommand
import me.rgunny.kachi.collector.application.port.inbound.collection.CollectNewsUseCase
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectionRunResult
import me.rgunny.kachi.collector.application.port.outbound.news.model.CollectedArticle
import me.rgunny.kachi.collector.application.port.outbound.collection.CollectionRunPersistencePort
import me.rgunny.kachi.collector.application.port.outbound.keyword.KeywordReaderPort
import me.rgunny.kachi.collector.application.port.outbound.news.NewsExcerptPort
import me.rgunny.kachi.collector.application.port.outbound.news.NewsPersistencePort
import me.rgunny.kachi.collector.application.port.outbound.news.NewsProviderPort
import me.rgunny.kachi.collector.application.port.outbound.news.model.SaveNewsResult
import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxEventSerializer
import me.rgunny.kachi.collector.application.port.outbound.outbox.model.NewsCollectedEvent
import me.rgunny.kachi.collector.application.port.outbound.outbox.model.toOutbox
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.CollectionRun
import me.rgunny.kachi.collector.domain.CollectionTargetType
import me.rgunny.kachi.collector.domain.News
import me.rgunny.kachi.collector.domain.NewsExcerpt
import me.rgunny.kachi.collector.domain.NewsLanguage
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.NewsTitle
import me.rgunny.kachi.collector.domain.NewsUrl
import me.rgunny.kachi.collector.domain.ProviderFailureReason
import me.rgunny.kachi.collector.domain.ProviderCollectionResult
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

@Service
class CollectNewsService(
    private val keywordReaderPort: KeywordReaderPort,
    private val newsProviderPorts: List<NewsProviderPort>,
    private val newsExcerptPort: NewsExcerptPort?,
    private val keywordRotation: ProviderKeywordRotation,
    private val newsPersistencePort: NewsPersistencePort,
    private val collectionRunPersistencePort: CollectionRunPersistencePort,
    private val eventSerializer: CollectorOutboxEventSerializer,
    private val policy: CollectNewsPolicy,
    private val clock: Clock
) : CollectNewsUseCase {

    override suspend fun collect(command: CollectNewsCommand): CollectionRunResult {

        // 1. 수집 대상 키워드와 provider를 확정한다.
        val keywords = command.keywords.ifEmpty {
            keywordReaderPort.findActiveKeywords()
        }
        // 발췌문을 주지 않는 provider가 앞인 순서 (발췌문을 찾는 요청이 키워드 검색보다 요청 수를 먼저 씀)
        val providers = newsProviderPorts
            .filter { provider -> command.sources.isEmpty() || provider.source in command.sources }
            .sortedBy { it.providesExcerpt }

        // 2. 수집 실행을 RUNNING 상태로 먼저 저장한다.
        val startedRun = collectionRunPersistencePort.save(
            CollectionRun.start(
                targetType = CollectionTargetType.NEWS,
                requestedKeywords = keywords.size,
                startedAt = Instant.now(clock)
            )
        )

        // 3. provider별 수집 결과를 만든다. 일부 provider 실패는 전체 예외로 올리지 않고, 취소는 그대로 올린다.
        val budgets = newsProviderPorts.associate { it.source to RequestBudget(it.maxRequestsPerRun) }
        val excerptFiller = NewsExcerptFiller(
            newsExcerptPort = newsExcerptPort,
            budget = budgets[newsExcerptPort?.source] ?: RequestBudget(null)
        )
        val providerResults = providers.map { provider ->
            runCatching {
                collectWithinBudget(
                    provider = provider,
                    keywords = keywords,
                    rotates = command.keywords.isEmpty() && provider.maxRequestsPerRun != null,
                    budget = budgets.getValue(provider.source),
                    excerptFiller = excerptFiller
                )
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                val failureReason = (error as? NewsProviderException)?.failureReason ?: ProviderFailureReason.UNKNOWN
                logProviderFailure(provider.source, failureReason, error)
                ProviderCollectionResult.failure(
                    source = provider.source,
                    failureReason = failureReason,
                    failureMessage = error.toFailureMessage()
                )
            }
        }

        // 4. provider 결과를 기준으로 CollectionRun을 성공/부분 실패/실패로 완료한다.
        val completedRun = collectionRunPersistencePort.save(
            startedRun.complete(
                providerResults = providerResults,
                finishedAt = Instant.now(clock)
            )
        )

        return CollectionRunResult.from(completedRun)
    }

    /**
     * [budget]이 허락하는 키워드까지만 수집하는 함수.
     *
     * [rotates]가 `false`면(키워드를 지정한 수집, 제한이 없는 provider) 다음 실행이 이어서 부를 키워드를 남기지 않는다.
     */
    private suspend fun collectWithinBudget(
        provider: NewsProviderPort,
        keywords: List<CollectedKeyword>,
        rotates: Boolean,
        budget: RequestBudget,
        excerptFiller: NewsExcerptFiller
    ): ProviderCollectionResult {
        val orderedKeywords = if (rotates) keywordRotation.order(provider.source, keywords) else keywords
        val calledKeywords = orderedKeywords.takeWhile { budget.tryUse() }
        val result = collectWithProvider(provider, calledKeywords, excerptFiller, Instant.now(clock))

        if (calledKeywords.size < orderedKeywords.size) {
            log.info(
                "News keywords left uncalled by request limit: source={}, requested={}, called={}",
                provider.source,
                orderedKeywords.size,
                calledKeywords.size
            )
            if (rotates) {
                keywordRotation.startNextRunFrom(provider.source, orderedKeywords[calledKeywords.size])
            }
        }

        return result
    }

    private suspend fun collectWithProvider(
        provider: NewsProviderPort,
        keywords: List<CollectedKeyword>,
        excerptFiller: NewsExcerptFiller,
        collectedAt: Instant
    ): ProviderCollectionResult {
        
        // 1. 하나의 provider를 모든 키워드로 조회한다.
        val collectedArticles = keywords.flatMap { keyword ->
            provider.collect(keyword).map { article ->
                CollectedArticleWithKeyword(article = article, keyword = keyword)
            }
        }

        // 2. provider 응답을 News 도메인으로 변환하고, 발행된 지 오래된 기사를 뺀다.
        val candidates = collectedArticles
            .map { it.toNews(collectedAt) }
            .filter { policy.accepts(it.publishedAt, it.collectedAt) }

        // 3. 남은 기사 중 같은 URL은 키워드를 합쳐 하나로 만든다.
        val mergedCandidates = mergeCandidatesByUrl(candidates)
        val batchDuplicateCount = candidates.size - mergedCandidates.size

        // 4. 이미 저장된 URL은 저장 대상에서 제외한다.
        val existingUrlHashes = newsPersistencePort.findExistingUrlHashes(
            source = provider.source,
            mergedCandidates.map { it.urlHash }.toSet()
        )
        val newCandidates = mergedCandidates.filter { it.urlHash !in existingUrlHashes }
        var savedCount = 0
        var duplicateCount = batchDuplicateCount + (mergedCandidates.size - newCandidates.size)

        // 5. 발췌문을 주지 않는 provider의 기사는 저장하기 직전에 발췌문을 채운다.
        // 6. 저장 중 unique 충돌이 나면 실패가 아니라 중복으로 집계한다.
        for (candidate in newCandidates) {
            val news = if (provider.providesExcerpt) candidate else excerptFiller.fill(candidate)
            // 기사 저장과 발행 대기 행 기록이 한 트랜잭션이다. 소비자는 이 행의 payload만으로 기사를 안다.
            val event = NewsCollectedEvent.from(news)
            val outbox = event.toOutbox(payload = eventSerializer.serialize(event), now = Instant.now(clock))

            when (newsPersistencePort.save(news, outbox)) {
                SaveNewsResult.SAVED -> savedCount += 1
                SaveNewsResult.DUPLICATED -> duplicateCount += 1
            }
        }

        return ProviderCollectionResult.success(
            source = provider.source,
            fetchedCount = collectedArticles.size,
            savedCount = savedCount,
            duplicateCount = duplicateCount
        )
    }

    private data class CollectedArticleWithKeyword(
        val article: CollectedArticle,
        val keyword: CollectedKeyword
    ) {
        fun toNews(collectedAt: Instant): News {
            return News.create(
                source = article.source,
                title = NewsTitle.of(article.title),
                excerpt = NewsExcerpt.of(article.excerpt),
                url = NewsUrl.of(article.url),
                language = NewsLanguage.of(article.language),
                publishedAt = article.publishedAt,
                collectedAt = collectedAt,
                matchedKeywords = listOf(keyword)
            )
        }
    }

    // 저장 전 후보만 병합한다. News.create()로 새 id가 생기므로 저장된 News 병합에는 사용하지 않는다.
    private fun mergeCandidatesByUrl(candidates: List<News>): List<News> {
        return candidates.groupBy { it.source to it.urlHash }
            .values
            .map { sameUrlNews ->
                val first = sameUrlNews.first()
                News.create(
                    source = first.source,
                    title = first.title,
                    excerpt = first.excerpt,
                    url = first.url,
                    language = first.language,
                    publishedAt = first.publishedAt,
                    collectedAt = first.collectedAt,
                    matchedKeywords = sameUrlNews.flatMap { it.matchedKeywords }.distinct()
                )
            }
    }

    private fun Throwable.toFailureMessage(): String {
        return message
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: this::class.simpleName
            ?: UNKNOWN_FAILURE_MESSAGE
    }

    private fun logProviderFailure(source: NewsSource, failureReason: ProviderFailureReason, error: Throwable) {
        if (failureReason == ProviderFailureReason.UNKNOWN) {
            log.warn("News provider collection failed: source={}, reason={}", source, failureReason, error)
            return
        }
        log.warn(
            "News provider collection failed: source={}, reason={}, message={}",
            source,
            failureReason,
            error.toFailureMessage()
        )
    }

    private companion object {
        const val UNKNOWN_FAILURE_MESSAGE = "unknown provider failure"
        val log = LoggerFactory.getLogger(CollectNewsService::class.java)
    }
}
