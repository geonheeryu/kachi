package me.rgunny.kachi.user.adapter.inbound.web.oauth

import java.io.ObjectInputStream
import java.io.Serializable

/**
 * Java 역직렬화로 되읽힌 횟수를 세는 테스트 객체.
 */
class DeserializationProbe : Serializable {

    @Suppress("unused")
    private fun readObject(input: ObjectInputStream) {
        input.defaultReadObject()
        readCount += 1
    }

    companion object {
        private const val serialVersionUID = 1L

        var readCount = 0
            private set
    }
}
