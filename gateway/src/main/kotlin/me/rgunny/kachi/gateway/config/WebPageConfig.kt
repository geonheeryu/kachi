package me.rgunny.kachi.gateway.config

import java.time.Duration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.io.ClassPathResource
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.function.RouterFunction
import org.springframework.web.servlet.function.RouterFunctions.route
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse

/**
 * 화면 파일을 주는 경로의 설정.
 */
@Configuration
class WebPageConfig : WebMvcConfigurer {

    /**
     * 브라우저가 직접 열 수 있는 화면의 주소를 정하는 함수.
     *
     * `web/src/app/router.tsx`의 경로와 같아야 하고, 빠진 주소는 새로 고칠 때 404가 된다.
     */
    @Bean
    fun webPageRoutes(): RouterFunction<ServerResponse> {
        return route()
            .GET("/", ::indexPage)
            .GET("/login", ::indexPage)
            .GET("/channels", ::indexPage)
            .GET("/me", ::indexPage)
            .build()
    }

    override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
        // 이름에 내용의 해시가 든 파일
        registry.addResourceHandler("/assets/**")
            .addResourceLocations("classpath:/web/assets/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).immutable())
        registry.addResourceHandler("/favicon.svg")
            .addResourceLocations("classpath:/web/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(1)))
    }

    private fun indexPage(@Suppress("UNUSED_PARAMETER") request: ServerRequest): ServerResponse {
        return ServerResponse.ok()
            .contentType(MediaType.TEXT_HTML)
            // 새로 배포한 화면의 파일 이름을 바로 읽게 하는 값
            .cacheControl(CacheControl.noCache())
            .body(INDEX_PAGE)
    }

    private companion object {
        val INDEX_PAGE = ClassPathResource("web/index.html")
    }
}
