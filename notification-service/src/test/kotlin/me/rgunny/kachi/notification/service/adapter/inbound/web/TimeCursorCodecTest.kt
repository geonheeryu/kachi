package me.rgunny.kachi.notification.service.adapter.inbound.web

import java.util.Base64
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("TimeCursorCodec")
class TimeCursorCodecTest {

    @Test
    @DisplayName("주소에 그대로 실을 수 있는 문자열로 바꾸고 같은 위치로 되돌린다")
    fun roundTrip() {
        val cursor = TimeCursor(NOW.plusMillis(123), UUID.fromString("0198017f-4c00-7000-8000-000000000001"))

        val encoded = TimeCursorCodec.encode(cursor)

        assertEquals(true, encoded.matches(Regex("[A-Za-z0-9_-]+")))
        assertEquals(cursor, TimeCursorCodec.decode(encoded))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "2026-07-13T00:00:00Z", "yesterday|0198017f-4c00-7000-8000-000000000001",
            "2026-07-13T00:00:00Z|not-a-uuid", "2026-07-13T00:00:00Z|0198017f-4c00-7000-8000-000000000001|x",
            "+999999999-01-01T00:00:00Z|0198017f-4c00-7000-8000-000000000001"
        ]
    )
    @DisplayName("이 codec이 만들지 않은 값은 거부한다")
    fun rejectUnknownValue(value: String) {
        val encoded = Base64.getUrlEncoder().encodeToString(value.toByteArray())

        assertFailsWith<IllegalArgumentException> { TimeCursorCodec.decode(encoded) }
    }

    @Test
    @DisplayName("Base64가 아닌 값은 거부한다")
    fun rejectNotBase64() {
        assertFailsWith<IllegalArgumentException> { TimeCursorCodec.decode("%%%") }
    }
}
