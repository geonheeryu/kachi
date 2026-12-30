package me.rgunny.kachi.user.application.port.outbound.auth

import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredLoginCode
import java.time.Duration

/**
 * 소셜 로그인 결과를 gateway에 넘기는 일회용 코드의 저장소 포트.
 */
interface LoginCodeStorePort {

    /** [ttl]이 지나면 쓸 수 없는 코드를 저장하는 함수. */
    fun save(code: String, loginCode: StoredLoginCode, ttl: Duration)

    /**
     * 코드에 묶인 값을 읽으면서 코드를 지우는 함수.
     *
     * 같은 코드의 요청이 겹쳐도 하나만 값을 받는다.
     * 없거나 만료됐거나 이미 쓴 코드면 null이다.
     */
    fun consume(code: String): StoredLoginCode?
}
