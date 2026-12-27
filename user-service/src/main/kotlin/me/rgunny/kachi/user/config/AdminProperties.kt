package me.rgunny.kachi.user.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 관리자 계정 설정.
 */
@ConfigurationProperties(prefix = "kachi.admin")
class AdminProperties(
    val email: String,
    val password: String
)
