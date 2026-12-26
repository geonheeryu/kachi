package me.rgunny.kachi.experiments.notificationdbaccess

/** 지연 표본의 분위수(표본이 없으면 분위수는 `null`). */
data class LatencySummary(
    val count: Int,
    val p50Millis: Double?,
    val p95Millis: Double?,
    val p99Millis: Double?,
    val maxMillis: Double?,
)
