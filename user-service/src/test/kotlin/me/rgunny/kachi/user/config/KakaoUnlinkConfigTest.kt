package me.rgunny.kachi.user.config

import com.sun.net.httpserver.HttpServer
import me.rgunny.kachi.user.application.port.outbound.withdrawal.model.KakaoUnlinkResult
import me.rgunny.kachi.user.domain.ProviderUserId
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.assertEquals

@DisplayName("KakaoUnlinkConfig")
class KakaoUnlinkConfigTest {

    private val executor = Executors.newSingleThreadExecutor()
    private val finished = CountDownLatch(1)
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        this.executor = this@KakaoUnlinkConfigTest.executor
    }

    @AfterEach
    fun stopServer() {
        finished.countDown()
        server.stop(0)
        executor.shutdownNow()
    }

    @Test
    @DisplayName("설정한 주소에 설정한 어드민 키로 요청한다")
    fun requestWithProperties() {
        var authorization: String? = null
        server.createContext("/v1/user/unlink") { exchange ->
            authorization = exchange.requestHeaders.getFirst("Authorization")
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }

        assertEquals(KakaoUnlinkResult.UNLINKED, unlink())
        assertEquals("KakaoAK $ADMIN_KEY", authorization)
    }

    @Test
    @DisplayName("응답 제한 시간이 지나면 기다리지 않고 FAILED를 반환한다")
    fun stopWaitingForResponse() {
        server.createContext("/v1/user/unlink") { finished.await() }

        assertEquals(KakaoUnlinkResult.FAILED, unlink(readTimeout = Duration.ofMillis(200)))
    }

    private fun unlink(readTimeout: Duration = Duration.ofSeconds(5)): KakaoUnlinkResult {
        server.start()
        val properties = KakaoUnlinkProperties(
            baseUrl = "http://${server.address.hostString}:${server.address.port}",
            adminKey = ADMIN_KEY,
            connectTimeout = Duration.ofSeconds(3),
            readTimeout = readTimeout
        )
        return KakaoUnlinkConfig().kakaoUnlinkPort(properties).unlink(ProviderUserId.of("3141592653"))
    }

    companion object {
        private const val ADMIN_KEY = "test-kakao-admin-key"
    }
}
