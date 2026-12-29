package me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord.dto

import com.fasterxml.jackson.annotation.JsonProperty

/** Discord incoming webhook의 요청 본문. */
internal data class DiscordWebhookRequest(
    val content: String,
    @param:JsonProperty("allowed_mentions")
    val allowedMentions: DiscordAllowedMentions = DiscordAllowedMentions(),
)
