package me.rgunny.kachi.notification.routing.application.service

/**
 * RoutingJob eventKey를 만든다.
 *
 * 요약은 `{storyId}:{version}`, 격리는 `qrt:{quarantineId}`, 기사 제외는 `exc:{storyId}:{cutSeq}`다.
 * 접두가 없으면 version과 cutSeq가 같은 요약과 제외의 키가 겹친다.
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
