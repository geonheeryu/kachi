package me.rgunny.kachi.user.application.service.fake

import me.rgunny.kachi.user.application.port.outbound.keyword.KeywordPersistencePort
import me.rgunny.kachi.user.domain.CanonicalKey
import me.rgunny.kachi.user.domain.Keyword
import me.rgunny.kachi.user.domain.KeywordId

/**
 * 메모리 canonical 키워드 저장소(구독이 걸린 키워드는 [keywordIdsWithEnabledSubscription]으로 정함).
 */
class FakeKeywordPersistencePort(
    keywords: List<Keyword> = emptyList(),
    private val keywordIdsWithEnabledSubscription: Set<KeywordId> = emptySet()
) : KeywordPersistencePort {
    private val keywords = keywords.associateBy { it.id }.toMutableMap()
    val savedKeywords = mutableListOf<Keyword>()

    override fun findById(keywordId: KeywordId): Keyword? = keywords[keywordId]

    override fun findAllByIds(keywordIds: Set<KeywordId>): List<Keyword> = keywordIds.mapNotNull { keywords[it] }

    override fun findByCanonicalKey(canonicalKey: CanonicalKey): Keyword? =
        keywords.values.firstOrNull { it.canonicalKey == canonicalKey }

    override fun findAllByCanonicalKeys(canonicalKeys: Set<CanonicalKey>): List<Keyword> =
        keywords.values.filter { it.canonicalKey in canonicalKeys }

    override fun findAllWithEnabledSubscription(): List<Keyword> =
        keywords.values.filter { it.id in keywordIdsWithEnabledSubscription }

    override fun save(keyword: Keyword): Keyword {
        savedKeywords += keyword
        keywords[keyword.id] = keyword
        return keyword
    }
}
