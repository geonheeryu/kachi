package me.rgunny.kachi.ai.application.port.outbound.story.model

import java.time.Instant

/**
 * 요약할 때가 된 story를 찾는 조건.
 *
 * 요약할 기사가 있는 story가 아래 셋 가운데 하나에 들면 찾는다.
 *
 * @property firstWaitedSince 버전이 없는 story의 가장 오래된 미요약 기사가 이 시각까지 붙음
 * @property waitedSince 마지막 버전을 이 시각까지 만듦
 * @property fullSince 미요약 기사가 [minNewArticles]건 이상이고 마지막 버전을 이 시각까지 만듦
 */
data class SummaryDueCondition(
    val firstWaitedSince: Instant,
    val waitedSince: Instant,
    val fullSince: Instant,
    val minNewArticles: Int
)
