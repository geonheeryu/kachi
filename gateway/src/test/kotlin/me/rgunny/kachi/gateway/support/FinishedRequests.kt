package me.rgunny.kachi.gateway.support

import io.micrometer.common.KeyValue
import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationHandler
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.springframework.http.server.observation.ServerRequestObservationContext

/**
 * gateway가 처리를 끝낸 요청마다 지표에 싣는 tag를 모으는 handler.
 */
class FinishedRequests : ObservationHandler<ServerRequestObservationContext> {

    private val finished = LinkedBlockingQueue<Map<String, String>>()

    override fun supportsContext(context: Observation.Context): Boolean = context is ServerRequestObservationContext

    override fun onStop(context: ServerRequestObservationContext) {
        finished += context.lowCardinalityKeyValues.associate { tag: KeyValue -> tag.key to tag.value }
    }

    /** 끝난 요청이 [count]개 모일 때까지 기다려 그 tag를 돌려주는 함수. */
    fun await(count: Int): List<Map<String, String>> {
        return List(count) { checkNotNull(finished.poll(10, TimeUnit.SECONDS)) { "끝난 요청이 $count 개가 되지 않는다" } }
    }
}
