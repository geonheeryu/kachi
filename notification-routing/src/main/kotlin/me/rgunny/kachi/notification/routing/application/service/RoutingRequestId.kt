package me.rgunny.kachi.notification.routing.application.service

import me.rgunny.kachi.notification.contract.NotificationChannel

/**
 * 이벤트와 대상이 같으면 언제나 같은 requestId를 만드는 객체.
 */
object RoutingRequestId {

    fun forSummary(storyId: String, version: Long, recipientId: String, channel: NotificationChannel): String {
        return "sum:$storyId:$version:u:$recipientId:c:${channel.name}"
    }

    /** 격리와 기사 제외의 requestId를 만드는 함수. */
    fun forStoryProblem(eventKey: String, recipientId: String, channel: NotificationChannel): String {
        return "$eventKey:u:$recipientId:c:${channel.name}"
    }
}
