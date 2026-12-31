package me.rgunny.kachi.user.domain

import com.github.f4b6a3.uuid.UuidCreator
import java.util.UUID

/**
 * 채널 바인딩 식별자.
 */
@JvmInline
value class ChannelBindingId private constructor(
    val value: UUID
) {
    companion object {
        fun newId(): ChannelBindingId = ChannelBindingId(UuidCreator.getTimeOrderedEpoch())

        fun of(value: UUID): ChannelBindingId = ChannelBindingId(value)
    }
}
