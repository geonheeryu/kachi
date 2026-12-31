package me.rgunny.kachi.notification.routing.adapter.monitoring

/**
 * notification-routing이 발행하는 metric의 안정적인 운영 계약.
 */
object NotificationRoutingMetricContract {

    object Names {
        const val ROUTING = "kachi.notification.routing"
        const val ROUTING_DURATION = "kachi.notification.routing.duration"
        const val ROUTING_TARGET = "kachi.notification.routing.target"
        const val ROUTING_DELAY = "kachi.notification.routing.delay"
        const val ROUTING_DLT = "kachi.notification.routing.dlt"
        const val ROUTING_RETRY_OLDEST_AGE = "kachi.notification.routing.retry.oldest.age"
    }

    /** 허용한 저카디널리티 tag key. */
    object Tags {
        const val KIND = "kind"
        const val RESULT = "result"
    }

    /** ai 이벤트 1건의 라우팅 결과. */
    object Results {
        const val ROUTED = "routed"

        /** 라우팅을 끝냈지만 수신자가 0명인 결과. */
        const val NO_RECIPIENT = "no_recipient"
        const val SKIPPED = "skipped"
        const val INVALID = "invalid"
        const val CONFLICT = "conflict"
        const val FAILED = "failed"

        /** 0으로 등록할 결과 전부. */
        val ALL: List<String> = listOf(ROUTED, NO_RECIPIENT, SKIPPED, INVALID, CONFLICT, FAILED)
    }
}
