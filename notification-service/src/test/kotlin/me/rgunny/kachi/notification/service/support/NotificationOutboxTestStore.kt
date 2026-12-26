package me.rgunny.kachi.notification.service.support

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocumentMapper
import org.springframework.data.mongodb.core.ReactiveMongoTemplate

/**
 * 저장 조건 없이 outbox를 넣어 두는 테스트용 함수.
 */
internal suspend fun ReactiveMongoTemplate.putOutbox(outbox: NotificationOutbox): NotificationOutbox {
    save(NotificationOutboxDocumentMapper().toDocument(outbox)).awaitSingle()
    return outbox
}
