package me.rgunny.kachi.story.adapter.outbound.tei.dto

/**
 * `/info`의 `model_type`(값이 있는 키 하나가 서버의 모델 종류).
 */
data class TeiModelType(
    val embedding: TeiEmbeddingType? = null,
    val reranker: TeiClassifierType? = null,
    val classifier: TeiClassifierType? = null
)
