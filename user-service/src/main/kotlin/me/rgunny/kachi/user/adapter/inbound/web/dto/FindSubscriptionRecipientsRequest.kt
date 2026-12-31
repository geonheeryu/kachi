package me.rgunny.kachi.user.adapter.inbound.web.dto

import jakarta.validation.constraints.AssertTrue
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import me.rgunny.kachi.user.application.port.inbound.internal.model.FindSubscriptionRecipientsQuery

/**
 * 구독 수신자 조회 요청([cursor]가 null이면 첫 페이지, [limit]이 null이면 [DEFAULT_LIMIT]).
 */
data class FindSubscriptionRecipientsRequest(

    @field:Size(min = 1, max = FindSubscriptionRecipientsQuery.MAX_KEYWORDS)
    val keywords: List<String>,

    @field:Pattern(regexp = UUID_PATTERN)
    val cursor: String?,

    @field:Min(1)
    @field:Max(FindSubscriptionRecipientsQuery.MAX_LIMIT.toLong())
    val limit: Int?
) {

    /** null이거나 blank인 원소가 없는지 여부(JSON 배열의 null은 Kotlin 타입과 무관하게 들어옴). */
    @get:AssertTrue(message = "keywords에 null이나 blank 값을 넣을 수 없습니다")
    val isEveryKeywordPresent: Boolean
        get() = keywords.none { it.isNullOrBlank() }

    fun limitOrDefault(): Int = limit ?: DEFAULT_LIMIT

    companion object {
        const val DEFAULT_LIMIT = FindSubscriptionRecipientsQuery.MAX_LIMIT

        /** 하이픈을 포함한 36자 UUID 표기 */
        const val UUID_PATTERN = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    }
}
