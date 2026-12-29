package me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord.dto

/**
 * Discord가 본문에서 호출로 읽을 대상의 종류.
 *
 * 빈 목록이면 아무도 호출하지 않는다.
 * 요청에 없으면 Discord는 `@everyone`까지 모두 호출한다.
 */
internal data class DiscordAllowedMentions(
    val parse: List<String> = emptyList(),
)
