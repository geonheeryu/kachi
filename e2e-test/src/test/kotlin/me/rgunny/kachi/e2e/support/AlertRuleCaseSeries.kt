package me.rgunny.kachi.e2e.support

/** 시계열의 길이(분). */
private const val MINUTES = 140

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

/** Prometheus가 멈춘 동안(null)의 값이 없고, 다시 떠도 끊겼다는 표시를 쓰지 않은 시계열을 만드는 함수. */
fun gaugeAcrossOutage(valueAt: (Int) -> Number?): String = gauge(valueAt).replace("stale", "_")

/** 분마다 늘어나는 양을 쌓아 counter의 값으로 바꾸는 함수. */
fun counter(increaseAt: (Int) -> Int): String {
    val values = (0 until MINUTES).runningFold(0) { total, minute -> total + increaseAt(minute) }
    return gauge { values[it] }
}

fun constant(value: Number): String = gauge { value }

/** 0분에 시작해 1분에 60초씩 늘어나는 경과 시간이나 시각을 만드는 함수. */
fun aging(): String = gauge { it * 60 }
