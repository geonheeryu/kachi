package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.idempotency.NotificationDeduplicationPort
import java.time.Duration

/**
 * 잡은 키를 release까지 쥐고 acquire·release 호출을 기록하는 dedupe port fake.
 *
 * 지정하지 않은 키의 acquire 결과는 [acquireResult]를 따른다.
 */
class FakeDeduplicationPort(
    private val acquireResult: Boolean = true,
    private val acquireResults: Map<String, Boolean> = emptyMap(),
) : NotificationDeduplicationPort {
    val acquiredKeys = mutableListOf<Pair<String, Duration>>()
    val releasedKeys = mutableListOf<String>()

    /** 키별로 다음 release 한 번이 던질 예외. */
    val releaseFailures = mutableMapOf<String, RuntimeException>()
    private val heldKeys = mutableSetOf<String>()

    override suspend fun acquire(key: String, ttl: Duration): Boolean {
        acquiredKeys += key to ttl
        val acquirable = acquireResults[key] ?: acquireResult
        return acquirable && heldKeys.add(key)
    }

    override suspend fun release(key: String) {
        releaseFailures.remove(key)?.let { throw it }
        heldKeys -= key
        releasedKeys += key
    }
}
