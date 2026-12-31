package me.rgunny.kachi.notification.routing.application.port.inbound.routing.model

import java.time.Instant

/**
 * story 격리 1건의 라우팅 입력 모델.
 *
 * eventKey는 `{quarantineId}:{quarantinedAt epoch millis}`이고 storyId는 격리된 story의 id다.
 * reason은 격리 사유 코드다.
 */
data class RouteQuarantineCommand(
    val eventKey: String,
    val storyId: String,
    val reason: String,
    val quarantinedAt: Instant,
) {
    init {
        require(eventKey.isNotBlank()) { "eventKey must not be blank" }
        require(storyId.isNotBlank()) { "storyId must not be blank" }
        require(reason.isNotBlank()) { "reason must not be blank" }
    }
}
