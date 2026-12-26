package me.rgunny.kachi.experiments.notificationdbaccess

/** 커넥션 풀의 한 시점 상태. */
data class PoolState(
    val total: Int,
    val acquired: Int,
    val idle: Int,
    val pending: Int,
) {
    /** 빌려 간 것도 쉬는 것도 아닌 커넥션 수(r2dbc-mysql #349에서 `close()`에 걸린 커넥션). */
    val stranded: Int = total - acquired - idle
}
