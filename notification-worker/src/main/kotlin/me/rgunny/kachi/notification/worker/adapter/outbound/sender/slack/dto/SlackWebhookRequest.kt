package me.rgunny.kachi.notification.worker.adapter.outbound.sender.slack.dto

/** Slack incoming webhook의 요청 본문. */
internal data class SlackWebhookRequest(
    val text: String,
) {

    companion object {

        /** Slack의 제어 문자(`&`, `<`, `>`)가 원래 글자로 보이는 본문을 만드는 함수. */
        fun plain(message: String): SlackWebhookRequest {
            return SlackWebhookRequest(
                text = message.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            )
        }
    }
}
