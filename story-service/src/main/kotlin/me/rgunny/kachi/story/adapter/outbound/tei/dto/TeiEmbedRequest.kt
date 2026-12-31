package me.rgunny.kachi.story.adapter.outbound.tei.dto

/**
 * `POST /embed` 요청 본문([truncate]가 true면 한도를 넘는 입력을 서버가 자름).
 */
data class TeiEmbedRequest(
    val inputs: List<String>,
    val normalize: Boolean = true,
    val truncate: Boolean = true
)
