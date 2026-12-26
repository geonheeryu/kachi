package me.rgunny.kachi.experiments.notificationdbaccess

/** 취소를 거는 작업의 종류. */
enum class CancelKind(
    val label: String,
    val defaultWindowMicros: Long,
    /** 같은 알림에 되풀이해도 결과가 같은지 여부. */
    val repeatable: Boolean,
) {
    /** 트랜잭션 없는 조회 하나(r2dbc-mysql #347의 시작 직후 취소). */
    QUERY("query", 1_000, repeatable = true),

    /** 선점과 확정을 이어서 하는 발송 한 건. */
    DISPATCH("dispatch", 10_000, repeatable = false),

    /** BEGIN, SELECT 둘, INSERT 다섯, COMMIT으로 된 트랜잭션(r2dbc-mysql #354의 요청 모양). */
    MULTI("multi", 40_000, repeatable = false),

    /** 취소를 잡은 catch 안에서 `REQUIRES_NEW` 트랜잭션을 여는 조회(spring-framework #35774). */
    NESTED("nested", 60_000, repeatable = true),
}
