package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.adapter.outbound.llm.dto.ParsedKeywordExpansion
import me.rgunny.kachi.ai.adapter.outbound.llm.dto.ParsedStorySummary
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderPort
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmGenerationMetadata
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmKeywordExpansionResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmStorySummaryPlan
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmStorySummaryResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreparedLlmStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreviousStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.StorySummaryArticle
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.keyword.ExpandedKeyword
import me.rgunny.kachi.ai.domain.llm.KeywordExpansionPrompt
import me.rgunny.kachi.ai.domain.llm.LlmFailure
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmPrompt
import me.rgunny.kachi.ai.domain.llm.LlmUse
import me.rgunny.kachi.ai.domain.llm.StorySummaryPrompt
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper

/**
 * 모델 하나를 용도의 프롬프트로 부르고 응답을 용도의 결과로 옮기는 adapter.
 *
 * 프롬프트 입력을 JSON으로 직렬화해 [client]에 보내고, 받은 텍스트에서 JSON 객체를 꺼내 검증한다.
 * 전송과 API 규격은 [client]가 맡는다.
 * 응답이 용도의 계약에 맞지 않으면 [LlmFailureCode.LLM_INVALID_RESPONSE]의 [LlmProviderException]을 던진다.
 */
class PromptingLlmModel(
    private val client: LlmCompletionClient,
    private val jsonMapper: JsonMapper,
    private val model: LlmModel
) : LlmProviderPort {

    override fun prepareStorySummary(): PreparedLlmStorySummary {
        return PromptingPreparedStorySummary(
            plan = LlmStorySummaryPlan(
                provider = model.provider,
                promptVersion = StorySummaryPrompt.version
            ),
            model = this
        )
    }

    override suspend fun expandKeyword(
        keyword: AiKeyword,
        maxExpansions: Int
    ): LlmKeywordExpansionResult {
        val completion = complete(
            use = LlmUse.KEYWORD_EXPANSION,
            prompt = KeywordExpansionPrompt,
            input = KeywordExpansionPrompt.input(keyword, maxExpansions)
        )

        val expandedKeywords = parseKeywordExpansion(completion.content())
            .map(ExpandedKeyword::of)
            .take(maxExpansions)

        if (expandedKeywords.isEmpty()) {
            throw invalidResponse("LLM keyword expansion response is empty")
        }

        return LlmKeywordExpansionResult(
            expandedKeywords = expandedKeywords,
            metadata = metadata(completion, KeywordExpansionPrompt)
        )
    }

    override suspend fun summarizeStory(
        keywords: List<AiKeyword>,
        previousSummary: PreviousStorySummary?,
        articles: List<StorySummaryArticle>
    ): LlmStorySummaryResult {
        require(keywords.isNotEmpty()) { "story summary keywords are required" }
        require(articles.isNotEmpty()) { "story summary articles are required" }

        val completion = complete(
            use = LlmUse.STORY_SUMMARY,
            prompt = StorySummaryPrompt,
            input = StorySummaryPrompt.input(
                keywords = keywords,
                previousSummary = previousSummary?.let {
                    StorySummaryPrompt.PreviousSummary(title = it.title, content = it.content)
                },
                articles = articles.map(::promptStoryArticle)
            )
        )
        val parsed = parseStorySummary(completion.content())

        return LlmStorySummaryResult(
            title = parsed.title.trim(),
            content = parsed.content.trim(),
            sentiment = parsed.sentiment(),
            developmentKind = parsed.developmentKind()
                ?: throw invalidResponse("LLM story summary developmentKind is missing or unknown"),
            metadata = metadata(completion, StorySummaryPrompt)
        )
    }

    /**
     * 프롬프트의 system 메시지와 JSON으로 직렬화한 [input]을 user 메시지로 보낸다.
     */
    private suspend fun complete(
        use: LlmUse,
        prompt: LlmPrompt,
        input: Any
    ): LlmCompletion {
        return client.complete(
            LlmCompletionRequest(
                use = use,
                system = prompt.system,
                user = jsonMapper.writeValueAsString(input),
                maxOutputTokens = prompt.maxTokens
            )
        )
    }

    private fun parseKeywordExpansion(content: String): List<String> {
        val jsonObject = extractJsonObject(content, "LLM keyword expansion response must contain a JSON object")
        val parsed = runCatching {
            jsonMapper
                .readerFor(ParsedKeywordExpansion::class.java)
                .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .readValue<ParsedKeywordExpansion>(jsonObject)
        }.getOrElse { throw invalidResponse("LLM keyword expansion response is not a valid JSON object") }

        return parsed.keywords
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }

    private fun parseStorySummary(content: String): ParsedStorySummary {
        val jsonObject = extractJsonObject(content, "LLM story summary response must contain a JSON object")
        val parsed = runCatching {
            jsonMapper
                .readerFor(ParsedStorySummary::class.java)
                .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .readValue<ParsedStorySummary>(jsonObject)
        }.getOrElse { throw invalidResponse("LLM story summary response is not a valid JSON object") }

        if (parsed.title.isBlank()) {
            throw invalidResponse("LLM story summary title is empty")
        }
        if (parsed.content.isBlank()) {
            throw invalidResponse("LLM story summary content is empty")
        }

        return parsed
    }

    private fun LlmCompletion.content(): String {
        return text
            .trim()
            .takeIf { it.isNotBlank() }
            ?: throw invalidResponse("LLM response content is empty")
    }

    /**
     * content에서 첫 `{`부터 마지막 `}`까지를 JSON 객체로 잘라 낸다.
     *
     * 일부 provider는 JSON 모드에서도 markdown code fence나 설명 문장을 덧붙인다.
     * 없으면 [missingMessage]로 [LlmProviderException]을 던진다.
     */
    private fun extractJsonObject(
        content: String,
        missingMessage: String
    ): String {
        val startIndex = content.indexOf('{')
        val endIndex = content.lastIndexOf('}')

        if (startIndex !in 0..<endIndex) {
            throw invalidResponse(missingMessage)
        }

        return content.substring(startIndex, endIndex + 1)
    }

    private fun promptStoryArticle(article: StorySummaryArticle): StorySummaryPrompt.Article {
        return StorySummaryPrompt.Article(
            source = article.source,
            title = article.title,
            excerpt = article.excerpt,
            publishedAt = article.publishedAt
        )
    }

    private fun metadata(
        completion: LlmCompletion,
        prompt: LlmPrompt
    ): LlmGenerationMetadata {
        return LlmGenerationMetadata(
            provider = model.provider,
            requestedModel = model.code,
            model = completion.servedModel,
            promptVersion = prompt.version,
            tokenUsage = completion.usage
        )
    }

    private fun invalidResponse(message: String): LlmProviderException {
        return LlmProviderException(
            LlmFailure(
                code = LlmFailureCode.LLM_INVALID_RESPONSE,
                provider = model.provider,
                message = message
            )
        )
    }
}
