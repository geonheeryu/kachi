package me.rgunny.kachi.e2e.support

/** 시계열의 길이(분). */
private const val MINUTES = 60

/** 분마다의 값을 promtool의 표기로 바꾸는 함수(null이면 그 분에 시계열이 없음). */
fun gauge(valueAt: (Int) -> Number?): String {
    val values = (0 until MINUTES).map(valueAt)
    return values.withIndex().joinToString(" ") { (minute, value) ->
        when {
            value != null -> value.toString()
            minute > 0 && values[minute - 1] != null -> "stale"
            else -> "_"
        }
    }
}

/** 분마다 늘어나는 양을 쌓아 counter의 값으로 바꾸는 함수. */
fun counter(increaseAt: (Int) -> Int): String {
    val values = (0 until MINUTES).runningFold(0) { total, minute -> total + increaseAt(minute) }
    return gauge { values[it] }
}

fun constant(value: Number): String = gauge { value }
