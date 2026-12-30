package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import java.util.UUID
import org.springframework.security.oauth2.jwt.Jwt

/**
 * access token의 `sub`에서 조작한 관리자의 식별자를 읽는 함수.
 */
fun Jwt.adminId(): UUID = UUID.fromString(requireNotNull(subject) { "access token has no subject" })
