package me.rgunny.kachi.ai.domain.llm

import kotlin.math.ceil
import kotlin.math.floor

/**
 * 모델 하나에 한 번에 보낼 수 있는 입력의 크기와, 글자 수로 token 수를 어림하는 계수.
 *
 * 글자 수는 system prompt와 사용자 메시지를 더한 [String.length]다.
 *
 * @property maxInputTokens system prompt, 직전 요약, 기사를 합한 입력 token의 상한(채팅 형식이 더하는 token과 출력의 몫은 제외)
 * @property tokensPerCharMin 글자당 token의 하한. 보고된 입력 token이 이보다 적으면 서버가 입력을 자른 것으로 본다
 * @property tokensPerCharMax 글자당 token의 상한. 묶음의 크기는 이 값으로 어림한다
 */
data class LlmInputBudget(
    val maxInputTokens: Int,
    val tokensPerCharMin: Double,
    val tokensPerCharMax: Double
) {
    init {
        require(maxInputTokens >= 1) { "입력 token 예산은 1 이상이어야 합니다: $maxInputTokens" }
        require(tokensPerCharMin > 0) { "글자당 token의 하한은 양수여야 합니다: $tokensPerCharMin" }
        require(tokensPerCharMin <= tokensPerCharMax) {
            "글자당 token의 하한은 상한 이하여야 합니다: min=$tokensPerCharMin, max=$tokensPerCharMax"
        }
    }

    /**
     * 글자 [chars]개의 token 수를 많은 쪽으로 어림하는 함수.
     */
    fun estimate(chars: Int): Int = ceil(chars * tokensPerCharMax).toInt()

    fun fits(chars: Int): Boolean = estimate(chars) <= maxInputTokens

    /**
     * 글자 [chars]개를 보냈는데 보고된 입력 token이 너무 적어 입력이 잘린 것으로 볼지 판정하는 함수.
     */
    fun suspectsTruncation(chars: Int, inputTokens: Int): Boolean = inputTokens < floor(chars * tokensPerCharMin).toInt()
}
