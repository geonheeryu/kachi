package me.rgunny.kachi.gateway.config

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class WebPageConfigIntegrationTest : GatewayIntegrationTest() {

    @ParameterizedTest
    @ValueSource(strings = ["/", "/login", "/login?error=cancelled", "/channels", "/me"])
    fun `화면의 주소는 로그인하지 않아도 화면 파일을 준다`(path: String) {
        val response = send("GET", path)

        assertEquals(200, response.statusCode())
        assertTrue("""<div id="root">""" in response.body())
        assertEquals("no-cache", response.headers().firstValue("Cache-Control").get())
        assertTrue("script-src 'self'" in response.headers().firstValue("Content-Security-Policy").get())
    }

    @Test
    fun `화면의 라우터에 있는 주소를 모두 연다`() {
        val router = Files.readString(Path.of("../web/src/app/router.tsx"))
        val paths = Regex("""path: '([^'*]+)'""").findAll(router).map { "/" + it.groupValues[1].removePrefix("/") }.toList()

        assertTrue(paths.isNotEmpty())
        assertEquals(emptyList(), paths.filter { send("GET", it).statusCode() != 200 })
    }

    @Test
    fun `이름에 해시가 든 파일은 브라우저가 오래 보관하게 한다`() {
        val script = Regex("/assets/[^\"]+\\.js").find(send("GET", "/").body())!!.value

        val response = send("GET", script)

        assertEquals(200, response.statusCode())
        assertEquals("max-age=31536000, immutable", response.headers().firstValue("Cache-Control").get())
    }

    @ParameterizedTest
    @ValueSource(strings = ["/index.html", "/unknown", "/assets/none.js", "/web/index.html"])
    fun `없는 주소는 404다`(path: String) {
        assertEquals(404, send("GET", path).statusCode())
    }
}
