package me.rgunny.kachi.gateway.adapter.inbound.web

/**
 * 대역이 받은 요청 하나.
 */
data class ReceivedRequest(
    val method: String,
    val uri: String,
    val headers: Map<String, List<String>>,
    val body: String
)
