package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.inbound.keyword.model.ExpandKeywordsCommand
import me.rgunny.kachi.ai.application.port.inbound.keyword.model.ExpandKeywordsResult
import me.rgunny.kachi.ai.application.port.inbound.keyword.ExpandKeywordsUseCase

/**
 * 항상 실패하는 키워드 확장 유스케이스 fake.
 */
class FailingExpandKeywordsUseCase : ExpandKeywordsUseCase {
    var invokeCount = 0

    override suspend fun expand(command: ExpandKeywordsCommand): ExpandKeywordsResult {
        invokeCount += 1
        throw IllegalStateException("keyword expansion failed")
    }
}
