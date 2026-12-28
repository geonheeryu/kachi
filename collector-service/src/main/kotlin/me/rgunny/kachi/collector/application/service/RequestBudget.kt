package me.rgunny.kachi.collector.application.service

/**
 * 수집 실행 한 번에 provider 하나로 더 보낼 수 있는 요청 수.
 *
 * [remaining]이 null이면 제한이 없다.
 */
class RequestBudget(
    private var remaining: Int?
) {

    /**
     * 요청 하나를 쓰고, 남은 것이 없으면 `false`를 돌려주는 함수.
     */
    fun tryUse(): Boolean {
        val current = remaining ?: return true
        if (current == 0) {
            return false
        }
        remaining = current - 1

        return true
    }
}
