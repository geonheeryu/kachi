package me.rgunny.kachi.experiments.notificationdbaccess

/** MySQL을 부르는 방식. */
enum class Variant(val label: String) {
    /** r2dbc-pool과 `TransactionalOperator`를 코루틴에서 쓰는 방식. */
    R2DBC("r2dbc"),

    /** 커넥션 수만큼의 platform thread에서 JDBC를 부르는 방식. */
    JDBC_PLATFORM("jdbc-platform"),

    /** 호출마다 virtual thread를 만들어 JDBC를 부르는 방식. */
    JDBC_VIRTUAL("jdbc-virtual"),
}
