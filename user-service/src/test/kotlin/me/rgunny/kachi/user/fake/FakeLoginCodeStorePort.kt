package me.rgunny.kachi.user.fake

import me.rgunny.kachi.user.application.port.outbound.auth.LoginCodeStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredLoginCode
import java.time.Duration

/** 메모리 로그인 코드 저장소. */
class FakeLoginCodeStorePort : LoginCodeStorePort {
    val codes = mutableMapOf<String, StoredLoginCode>()
    var ttl: Duration? = null

    override fun save(code: String, loginCode: StoredLoginCode, ttl: Duration) {
        codes[code] = loginCode
        this.ttl = ttl
    }

    override fun consume(code: String): StoredLoginCode? = codes.remove(code)
}
