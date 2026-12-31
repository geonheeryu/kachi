package me.rgunny.kachi.gateway.adapter.inbound.web.session

import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.springframework.data.redis.serializer.SerializationException

class SessionValueSerializerTest {

    private val serializer = SessionValueSerializer()

    @Test
    fun `문자열과 정수는 타입까지 그대로 읽는다`() {
        for (value in listOf("s1", "", 14L, 1209600)) {
            assertEquals(value, serializer.deserialize(serializer.serialize(value)))
        }
        assertNull(serializer.deserialize(serializer.serialize(null)))
    }

    @Test
    fun `그 밖의 타입은 저장하지 않는다`() {
        assertFailsWith<SerializationException> { serializer.serialize(Instant.EPOCH) }
    }

    @Test
    fun `모르는 형식의 값은 읽지 않는다`() {
        assertFailsWith<SerializationException> { serializer.deserialize(byteArrayOf(0xAC.toByte(), 0xED.toByte())) }
    }
}
