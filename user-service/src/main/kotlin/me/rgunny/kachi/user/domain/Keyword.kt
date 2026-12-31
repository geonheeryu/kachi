package me.rgunny.kachi.user.domain

import java.time.Instant

/**
 * 정규화 값 [canonicalKey]마다 하나이고 사용자와 무관한 canonical 키워드([displayName]은 최초 등록 원문).
 */
class Keyword private constructor(
    val id: KeywordId,
    val canonicalKey: CanonicalKey,
    val displayName: KeywordName,
    val createdAt: Instant
) {
    companion object {

        fun create(
            displayName: KeywordName,
            createdAt: Instant
        ): Keyword {
            return Keyword(
                id = KeywordId.newId(),
                canonicalKey = CanonicalKey.of(displayName.value),
                displayName = displayName,
                createdAt = createdAt
            )
        }

        fun restore(
            id: KeywordId,
            canonicalKey: CanonicalKey,
            displayName: KeywordName,
            createdAt: Instant
        ): Keyword {
            return Keyword(
                id = id,
                canonicalKey = canonicalKey,
                displayName = displayName,
                createdAt = createdAt
            )
        }
    }
}
