package me.rgunny.kachi.ai.adapter.inbound.web.quarantine.response

import me.rgunny.kachi.ai.adapter.inbound.web.PageCursor
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantinesResult

/**
 * story 격리 기록 한 페이지의 응답.
 *
 * @property nextCursor 다음 페이지를 요청할 때 `cursor`로 보내는 값(마지막 페이지면 null)
 */
data class StoryQuarantineListResponse(
    val quarantines: List<StoryQuarantineResponse>,
    val nextCursor: String?
) {
    companion object {

        fun from(result: FindStoryQuarantinesResult): StoryQuarantineListResponse {
            return StoryQuarantineListResponse(
                quarantines = result.quarantines.map(StoryQuarantineResponse::from),
                nextCursor = result.next?.let { PageCursor(at = it.quarantinedAt, id = it.quarantineId.value).encode() }
            )
        }
    }
}
