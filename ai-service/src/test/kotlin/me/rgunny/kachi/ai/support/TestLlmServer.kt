package me.rgunny.kachi.ai.support

import tools.jackson.databind.json.JsonMapper

/**
 * OpenAI 호환 chat completions API를 흉내 내는 LLM provider stub.
 */
class TestLlmServer : AutoCloseable {
    private val server = TestStubServer()
    private val jsonMapper = JsonMapper.builder().build()

    val baseUrl: String get() = server.baseUrl
    val port: Int get() = server.port

    /** provider가 보낸 chat completions 요청 본문 목록. */
    val requests: List<String>
        get() = server.bodies[CHAT_COMPLETIONS_PATH].orEmpty().toList()

    fun enqueueSummary(
        title: String = "요약 제목",
        content: String = "요약 본문",
        sentiment: String = "NEUTRAL"
    ) {
        val summaryJson = jsonMapper.writeValueAsString(
            mapOf("title" to title, "content" to content, "sentiment" to sentiment)
        )
        server.enqueue(CHAT_COMPLETIONS_PATH, completion(summaryJson))
    }

    /** 큐가 비었을 때 계속 돌려줄 요약 응답을 두는 함수. */
    fun respondSummary(
        title: String = "요약 제목",
        content: String = "요약 본문",
        sentiment: String = "NEUTRAL"
    ) {
        val summaryJson = jsonMapper.writeValueAsString(
            mapOf("title" to title, "content" to content, "sentiment" to sentiment)
        )
        server.respond(CHAT_COMPLETIONS_PATH, completion(summaryJson))
    }

    fun enqueueStorySummary(
        title: String = "story 요약 제목",
        content: String = "story 요약 본문",
        sentiment: String = "NEUTRAL",
        developmentKind: String = "DEVELOPMENT"
    ) {
        val summaryJson = jsonMapper.writeValueAsString(
            mapOf(
                "title" to title,
                "content" to content,
                "sentiment" to sentiment,
                "developmentKind" to developmentKind
            )
        )
        server.enqueue(CHAT_COMPLETIONS_PATH, completion(summaryJson))
    }

    fun enqueueRateLimited(retryAfterSeconds: Long) {
        server.enqueue(
            CHAT_COMPLETIONS_PATH,
            TestStubResponse(
                statusCode = 429,
                headers = mapOf("Retry-After" to retryAfterSeconds.toString()),
                body = """{"error":{"message":"rate limited"}}"""
            )
        )
    }

    fun enqueueClientError() {
        server.enqueue(
            CHAT_COMPLETIONS_PATH,
            TestStubResponse(statusCode = 400, body = """{"error":{"message":"bad request"}}""")
        )
    }

    fun enqueueServerError() {
        server.enqueue(
            CHAT_COMPLETIONS_PATH,
            TestStubResponse(statusCode = 500, body = """{"error":{"message":"internal error"}}""")
        )
    }

    fun reset() {
        server.reset()
    }

    override fun close() {
        server.close()
    }

    private fun completion(content: String): TestStubResponse {
        val body = jsonMapper.writeValueAsString(
            mapOf(
                "model" to "test-model",
                "choices" to listOf(mapOf("message" to mapOf("role" to "assistant", "content" to content))),
                "usage" to mapOf("prompt_tokens" to 10, "completion_tokens" to 20)
            )
        )
        return TestStubResponse(statusCode = 200, body = body)
    }

    companion object {
        const val CHAT_COMPLETIONS_PATH = "/chat/completions"
    }
}
