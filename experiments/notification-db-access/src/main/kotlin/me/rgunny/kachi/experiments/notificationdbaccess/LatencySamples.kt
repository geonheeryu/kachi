package me.rgunny.kachi.experiments.notificationdbaccess

/**
 * 나노초 지연 표본의 모음.
 *
 * 한 코루틴이 순서대로 쓰고, 읽기는 그 코루틴이 끝난 뒤에 한다.
 */
class LatencySamples {

    private var values = LongArray(1_024)
    private var size = 0

    fun add(nanos: Long) {
        if (size == values.size) {
            values = values.copyOf(size * 2)
        }
        values[size++] = nanos
    }

    private fun toArray(): LongArray = values.copyOf(size)

    companion object {

        /** 표본을 합쳐 밀리초 분위수로 줄이는 함수. */
        fun summarize(samples: Collection<LatencySamples>): LatencySummary {
            val sorted = LongArray(samples.sumOf { it.size })
            var offset = 0
            samples.forEach { part ->
                part.toArray().copyInto(sorted, offset)
                offset += part.size
            }
            sorted.sort()
            return LatencySummary(
                count = sorted.size,
                p50Millis = sorted.percentile(0.50),
                p95Millis = sorted.percentile(0.95),
                p99Millis = sorted.percentile(0.99),
                maxMillis = sorted.percentile(1.0),
            )
        }

        private fun LongArray.percentile(rank: Double): Double? {
            if (isEmpty()) {
                return null
            }
            val index = Math.ceil(rank * size).toInt().coerceIn(1, size) - 1
            return this[index] / 1_000_000.0
        }
    }
}
