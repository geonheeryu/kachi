package me.rgunny.kachi.notification.routing.application.service

/**
 * 이벤트 종류마다 서로 겹치지 않는 RoutingJob eventKey를 만드는 객체.
 */
object RoutingEventKey {

    fun forSummary(storyId: String, version: Long): String {
        return "$storyId:$version"
    }

    fun forQuarantine(quarantineId: String): String {
        return "qrt:$quarantineId"
    }

    fun forExclusion(storyId: String, cutSeq: Long): String {
        return "exc:$storyId:$cutSeq"
    }
}
