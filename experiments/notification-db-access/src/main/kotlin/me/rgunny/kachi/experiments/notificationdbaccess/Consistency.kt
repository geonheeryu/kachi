package me.rgunny.kachi.experiments.notificationdbaccess

/** 실행이 끝난 뒤 DB에 남은 행 수와 어긋난 항목. */
data class Consistency(
    val statuses: Map<String, Long>,
    val outbox: Map<String, Long>,
    val histories: Map<String, Long>,
    val violations: List<String>,
)
