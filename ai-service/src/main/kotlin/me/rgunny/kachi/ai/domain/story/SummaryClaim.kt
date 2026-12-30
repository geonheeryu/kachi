package me.rgunny.kachi.ai.domain.story

import java.time.Instant
import java.util.UUID

/**
 * 워커 하나가 story의 요약을 맡았다는 표시.
 *
 * @property token 맡을 때마다 새로 만드는 식별자
 * @property expiresAt 이 시각까지 연장되지 않으면 다른 워커가 이어 맡는다
 */
data class SummaryClaim(
    val token: UUID,
    val expiresAt: Instant
) {

    /**
     * [now]에 만료됐는지 판정하는 함수.
     */
    fun expired(now: Instant): Boolean = !expiresAt.isAfter(now)
}
