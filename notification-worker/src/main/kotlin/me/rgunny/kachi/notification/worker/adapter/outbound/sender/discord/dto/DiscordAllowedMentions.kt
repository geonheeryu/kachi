package me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord.dto

/**
 * 본문의 mention 가운데 Discord가 알릴 대상의 종류.
 *
 * 빈 목록이면 아무에게도 알리지 않는다.
 * 요청에 없으면 Discord는 `@everyone`까지 모두 알린다.
 */
internal data class DiscordAllowedMentions(
    val parse: List<String> = emptyList(),
)
