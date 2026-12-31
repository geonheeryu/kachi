package me.rgunny.kachi.ai.application.port.outbound.story.model

import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine

/**
 * 한 트랜잭션으로 쓸 story 병합.
 *
 * @property seqOffset 흡수된 story의 워터마크 위 기사의 일련번호에 더할 값
 * @property splitPendings 흡수된 story에서 분리 응답을 기다리던 기사의 이동
 * @property closedQuarantine 병합으로 닫힌 격리 기록(흡수된 story가 격리 중이 아니었으면 null)
 * @property exclusionNotice 흡수된 story가 알리지 않은 제외 기사의 이벤트(그런 기사가 없으면 null)
 */
data class StoryMerge(
    val absorbed: StoryChange,
    val absorbing: StoryChange,
    val seqOffset: Long,
    val splitPendings: List<StoryArticleChange>,
    val closedQuarantine: StoryQuarantine?,
    val exclusionNotice: AiOutbox?
)
