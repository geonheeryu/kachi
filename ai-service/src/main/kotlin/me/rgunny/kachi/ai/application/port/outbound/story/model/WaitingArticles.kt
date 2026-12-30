package me.rgunny.kachi.ai.application.port.outbound.story.model

import java.time.Instant

/**
 * 처리를 기다리는 기사의 집계.
 *
 * @property oldestSince 가장 오래 기다린 기사가 기다리기 시작한 시각(그런 기사가 없으면 null)
 */
data class WaitingArticles(
    val count: Int,
    val oldestSince: Instant?
)
