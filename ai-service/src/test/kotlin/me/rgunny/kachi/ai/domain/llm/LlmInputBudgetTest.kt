package me.rgunny.kachi.ai.domain.llm

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@DisplayName("LlmInputBudget")
class LlmInputBudgetTest {
    private val budget = LlmInputBudget(maxInputTokens = 100, tokensPerCharMin = 0.25, tokensPerCharMax = 0.5)

    @Test
    @DisplayName("token 수는 글자당 token의 상한으로 어림해 올린다")
    fun estimateWithUpperBound() {
        assertEquals(50, budget.estimate(100))
        assertEquals(51, budget.estimate(101))
    }

    @Test
    @DisplayName("어림한 token 수가 예산과 같으면 들어가고 넘으면 들어가지 않는다")
    fun fitsUpToBudget() {
        assertTrue(budget.fits(200))
        assertFalse(budget.fits(201))
    }

    @Test
    @DisplayName("보고된 입력 token이 글자당 token의 하한보다 적으면 잘린 입력으로 본다")
    fun suspectTruncationBelowLowerBound() {
        assertFalse(budget.suspectsTruncation(chars = 100, inputTokens = 25))
        assertTrue(budget.suspectsTruncation(chars = 100, inputTokens = 24))
    }

    @Test
    @DisplayName("예산은 1 이상이고 글자당 token의 하한은 0보다 크고 상한 이하여야 한다")
    fun rejectInvalidValues() {
        assertFailsWith<IllegalArgumentException> { budget.copy(maxInputTokens = 0) }
        assertFailsWith<IllegalArgumentException> { budget.copy(tokensPerCharMin = 0.0) }
        assertFailsWith<IllegalArgumentException> { budget.copy(tokensPerCharMin = 0.6) }
    }
}
