package me.rgunny.kachi.story.fake

import kotlin.math.sqrt
import kotlin.random.Random

/** [text]의 해시를 seed로 만든 [dimension] 차원 단위 벡터를 돌려주는 함수. */
internal fun deterministicUnitVector(text: String, dimension: Int): FloatArray {
    val random = Random(text.hashCode())
    val values = FloatArray(dimension) { random.nextFloat() * 2 - 1 }
    val norm = sqrt(values.sumOf { it.toDouble() * it }).toFloat()

    return FloatArray(values.size) { values[it] / norm }
}
