package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.domain.UserId

/**
 * userId를 부호 없는 16바이트 순으로 비교하는 Comparator.
 */
object UserIdByteOrder : Comparator<UserId> {

    override fun compare(left: UserId, right: UserId): Int {
        val high = java.lang.Long.compareUnsigned(left.value.mostSignificantBits, right.value.mostSignificantBits)
        if (high != 0) return high

        return java.lang.Long.compareUnsigned(left.value.leastSignificantBits, right.value.leastSignificantBits)
    }
}
