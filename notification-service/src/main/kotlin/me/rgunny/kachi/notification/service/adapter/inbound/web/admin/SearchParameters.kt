package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import org.springframework.util.MultiValueMap

private const val STATUS = "status"

/**
 * 값이 비었거나 상태가 아닌데 여러 번 적힌 조건을 거부하는 함수.
 */
internal fun MultiValueMap<String, String>.requireSingleValues() {
    forEach { (name, values) ->
        require(values.none { it.isNullOrBlank() }) { "$name must not be blank" }
        require(name == STATUS || values.size == 1) { "$name must appear once" }
    }
}

/**
 * 쉼표로 나눈 상태 가운데 빈 값이 있으면 거부하는 함수.
 */
internal fun <T : Any> Set<T?>.requireNoBlank(): Set<T> {
    return mapTo(mutableSetOf()) { requireNotNull(it) { "$STATUS must not be blank" } }
}
