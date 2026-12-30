package me.rgunny.kachi.notification.worker.adapter.outbound.sender

import org.springframework.web.util.DefaultUriBuilderFactory
import java.net.URI

/**
 * webhook 주소를 요청 URI로 바꾸는 파서.
 */
internal object WebhookUriParser {
    private val SCHEMES = setOf("http", "https")

    // WebClient가 문자열 주소를 인코딩하는 방식과 같은 factory
    private val uriBuilderFactory = DefaultUriBuilderFactory()

    /**
     * 주소를 http·https URI로 해석하고, 해석하지 못하면 null을 돌려주는 함수.
     *
     * 해석 예외의 message에는 주소가 들어 있어 예외를 밖으로 내보내지 않는다.
     */
    fun parseOrNull(address: String): URI? {
        val uri = try {
            uriBuilderFactory.expand(address)
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: IllegalStateException) {
            return null
        }
        return uri.takeIf { it.scheme?.lowercase() in SCHEMES && it.host != null }
    }
}
