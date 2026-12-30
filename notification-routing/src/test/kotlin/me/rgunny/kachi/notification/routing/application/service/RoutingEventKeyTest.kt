package me.rgunny.kachi.notification.routing.application.service

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

@DisplayName("RoutingEventKey")
class RoutingEventKeyTest {

    @Test
    @DisplayName("요약 eventKey는 {storyId}:{version}이다")
    fun forSummary() {
        assertEquals("story-1:3", RoutingEventKey.forSummary("story-1", 3))
    }

    @Test
    @DisplayName("격리 eventKey는 qrt:{quarantineId}다")
    fun forQuarantine() {
        assertEquals("qrt:quarantine-1", RoutingEventKey.forQuarantine("quarantine-1"))
    }

    @Test
    @DisplayName("기사 제외 eventKey는 exc:{storyId}:{cutSeq}이고 같은 번호의 요약과 겹치지 않는다")
    fun forExclusion() {
        assertEquals("exc:story-1:3", RoutingEventKey.forExclusion("story-1", 3))
        assertNotEquals(RoutingEventKey.forSummary("story-1", 3), RoutingEventKey.forExclusion("story-1", 3))
    }
}
