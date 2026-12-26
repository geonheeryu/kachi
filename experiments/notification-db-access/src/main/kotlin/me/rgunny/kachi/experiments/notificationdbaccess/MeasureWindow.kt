package me.rgunny.kachi.experiments.notificationdbaccess

/** 예열이 끝난 뒤 표본을 남기는 `System.nanoTime` 구간. */
class MeasureWindow(warmupSeconds: Int, measureSeconds: Int) {

    val startNanos: Long = System.nanoTime() + warmupSeconds * 1_000_000_000L
    val endNanos: Long = startNanos + measureSeconds * 1_000_000_000L

    fun isOpen(): Boolean = System.nanoTime() - endNanos < 0

    fun contains(nanos: Long): Boolean = nanos - startNanos >= 0 && nanos - endNanos < 0
}
