package me.rgunny.kachi.gateway.adapter.inbound.web

import org.springframework.core.io.ClassPathResource
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse

/**
 * 화면의 주소를 연 브라우저에 주는 화면 파일의 응답.
 */
object IndexPageResponse {

    private val INDEX_PAGE = ClassPathResource("web/index.html")

    /** 화면 파일을 담은 응답을 만드는 함수. */
    fun of(@Suppress("UNUSED_PARAMETER") request: ServerRequest): ServerResponse {
        return ServerResponse.ok()
            .contentType(MediaType.TEXT_HTML)
            // 새로 배포한 화면의 파일 이름을 바로 읽게 하는 값
            .cacheControl(CacheControl.noCache())
            .body(INDEX_PAGE)
    }
}
