package me.rgunny.kachi.ai.adapter.inbound.web

import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.web.server.ServerWebInputException

@DisplayName("PageCursor")
class PageCursorTest {

    @Test
    @DisplayName("주소에 싣는 문자열로 바꿨다가 같은 위치로 읽는다")
    fun roundTrip() {
        val cursor = PageCursor(at = AiTestFixture.NOW, id = AiTestFixture.NEWS_ID)

        assertEquals(cursor, PageCursor.decode(cursor.encode()))
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "", "%%%", "no-separator", "|", "2026-06-03T00:00:00Z|not-a-uuid",
            "+1000000000-01-01T00:00:00Z|018f0000-0000-7000-8000-000000000001"
        ]
    )
    @DisplayName("읽을 수 없는 문자열은 잘못된 요청이다")
    fun rejectInvalid(value: String) {
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray())

        assertFailsWith<ServerWebInputException> { PageCursor.decode(encoded) }
        assertFailsWith<ServerWebInputException> { PageCursor.decode(value) }
    }
}
