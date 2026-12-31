package me.rgunny.kachi.e2e.support

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * 받은 쿠키를 그 주소에 다시 보내고, redirect는 따라가지 않고 돌려주는 HTTP 클라이언트.
 */
class BrowserHttp {
    private val client = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(5))
        .build()
    private val cookies = mutableMapOf<String, MutableMap<String, String>>()

    fun send(
        method: String,
        uri: URI,
        headers: Map<String, String> = emptyMap(),
        body: String? = null
    ): HttpResponse<String> {
        val publisher = body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()
        val request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).method(method, publisher)
        headers.forEach(request::header)
        val jar = cookies.getOrPut(uri.authority) { mutableMapOf() }
        if (jar.isNotEmpty()) {
            request.header("Cookie", jar.entries.joinToString("; ") { (name, value) -> "$name=$value" })
        }

        return client.send(request.build(), HttpResponse.BodyHandlers.ofString()).also { keepCookies(jar, it) }
    }

    /** 302 응답에서 다음에 갈 주소를 읽는 함수. */
    fun redirect(uri: URI, headers: Map<String, String> = emptyMap()): URI {
        val response = send("GET", uri, headers)
        check(response.statusCode() == 302) { "${uri.path}의 응답이 302가 아니다: ${response.statusCode()} ${response.body()}" }

        return uri.resolve(response.headers().firstValue("Location").orElseThrow())
    }

    fun cookie(uri: URI, name: String): String = cookies.getValue(uri.authority).getValue(name)

    private fun keepCookies(jar: MutableMap<String, String>, response: HttpResponse<String>) {
        response.headers().allValues("Set-Cookie").forEach { header ->
            val name = header.substringBefore("=")
            if ("max-age=0" in header.lowercase()) {
                jar.remove(name)
            } else {
                jar[name] = header.substringBefore(";").substringAfter("=")
            }
        }
    }
}
