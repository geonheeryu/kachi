package me.rgunny.kachi.gateway.fake

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import me.rgunny.kachi.gateway.application.port.outbound.session.RefreshLockPort

/**
 * 메모리에 lock을 두는 [RefreshLockPort]의 대역.
 */
class FakeRefreshLockPort : RefreshLockPort {

    val owners = ConcurrentHashMap<String, String>()

    override fun tryAcquire(sessionId: String): String? {
        val owner = UUID.randomUUID().toString()
        return owner.takeIf { owners.putIfAbsent(sessionId, owner) == null }
    }

    override fun release(sessionId: String, owner: String) {
        owners.remove(sessionId, owner)
    }
}
