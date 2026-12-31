package me.rgunny.kachi.notification.routing.application.port.outbound.recipient

import me.rgunny.kachi.notification.routing.application.port.outbound.recipient.model.Recipient
import me.rgunny.kachi.notification.routing.application.port.outbound.recipient.model.RecipientPage

/**
 * 발송할 수 있는 수신자 x 채널을 조회하는 출력 포트(해당하는 수신자가 없으면 빈 목록).
 *
 * 조회에 실패하면 RecipientReaderException을 던진다.
 */
interface RecipientReaderPort {

    /**
     * [keywords] 중 하나라도 구독한 수신자 x 채널을 한 페이지씩 읽는 함수([cursor]가 null이면 첫 페이지).
     */
    suspend fun findSubscribers(keywords: Set<String>, cursor: String?): RecipientPage

    /** 관리자 x 채널을 읽는 함수. */
    suspend fun findAdmins(): List<Recipient>

    companion object {
        /** 구독 수신자를 한 번 조회할 때 넘길 수 있는 키워드 수. */
        const val MAX_KEYWORDS = 100
    }
}
