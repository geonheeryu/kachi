package me.rgunny.kachi.experiments.notificationdbaccess

/** 부하의 종류. */
enum class Scenario(val label: String) {
    /** 선점과 확정을 이어서 하는 발송 한 건. */
    DISPATCH("dispatch"),

    /** 선점과 확정 사이에 non-blocking 대기가 있는 발송 한 건. */
    HOLD("hold"),

    /** outbox를 `SKIP LOCKED`로 가져와 한 트랜잭션에 확정하는 묶음 처리. */
    BATCH("batch"),

    /** 트랜잭션 없는 조회 하나. */
    READ("read"),

    /** 쿼리와 트랜잭션 도중의 코루틴 취소. */
    CANCEL("cancel"),
}
