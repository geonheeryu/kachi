package me.rgunny.kachi.e2e.support

/**
 * [TestStubServer]가 받은 HTTP 요청 하나.
 *
 * [queryParameters]는 URL 디코딩한 값이고 [headers]의 이름은 소문자다.
 * 둘 다 같은 이름이 여럿이면 첫 값이다.
 */
data class TestStubRequest(
    val path: String,
    val queryParameters: Map<String, String>,
    val headers: Map<String, String>,
    val body: String
)
