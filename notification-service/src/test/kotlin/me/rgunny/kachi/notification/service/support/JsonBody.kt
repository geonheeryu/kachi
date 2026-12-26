package me.rgunny.kachi.notification.service.support

import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * 응답 body를 JSON 트리로 읽는 도구.
 */
object JsonBody {
    private val mapper = JsonMapper.builder().build()

    fun parse(body: String?): JsonNode {
        return mapper.readTree(requireNotNull(body) { "response body is empty" })
    }
}
