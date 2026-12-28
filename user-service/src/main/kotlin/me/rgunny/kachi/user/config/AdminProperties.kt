package me.rgunny.kachi.user.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 관리자 계정 설정.
 *
 * data class면 toString에 비밀번호가 드러난다.
 */
@ConfigurationProperties(prefix = "kachi.admin")
class AdminProperties(
    val loginId: String,
    val password: String
)
