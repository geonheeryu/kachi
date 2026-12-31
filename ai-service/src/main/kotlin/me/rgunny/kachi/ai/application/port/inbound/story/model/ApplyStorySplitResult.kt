package me.rgunny.kachi.ai.application.port.inbound.story.model

import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * story 분리 반영의 결과.
 *
 * [storyId]는 기사가 도착한 story이고, 새 story가 이미 흡수됐으면 명령의 값과 다르다.
 * [movedCount]는 옮긴 기사 수다. 이미 알려진 기사와 다시 전달된 분리의 기사는 세지 않는다.
 * [answeredRequestCount]는 이 분리로 답을 받은 분리 요청의 수(관리자가 직접 나눈 분리면 0)다.
 */
data class ApplyStorySplitResult(
    val storyId: StoryId,
    val movedCount: Int,
    val answeredRequestCount: Int
)
