package me.rgunny.kachi.ai.adapter.inbound.web

object ApiPaths {
    const val ADMIN_ANY = "/admin/**"
    const val ADMIN_LLM_MODELS = "/admin/llm/models"
    const val ADMIN_LLM_MODEL_RESET = "$ADMIN_LLM_MODELS/{model}/reset"
    const val ADMIN_LLM_MODEL_PROBE = "$ADMIN_LLM_MODELS/{model}/probe"
    const val ADMIN_AI_KEYWORD_EXPANSIONS = "/admin/ai/keyword-expansions"
    const val ADMIN_AI_OUTBOXES = "/admin/ai/outboxes"
    const val ADMIN_AI_OUTBOX_RECOVER = "$ADMIN_AI_OUTBOXES/{outboxId}/recover"
    const val ADMIN_AI_STORY_SUMMARIES = "/admin/ai/story-summaries"
    const val ADMIN_AI_STORY_SUMMARY_RUN = "$ADMIN_AI_STORY_SUMMARIES/run"
    const val ADMIN_AI_STORY_QUARANTINES = "/admin/ai/story-quarantines"
    const val ADMIN_AI_STORY_QUARANTINE_RELEASE = "$ADMIN_AI_STORY_QUARANTINES/{storyId}/release"

    const val V1_ADMIN_ANY = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_ANY"
    const val V1_ADMIN_LLM_MODELS = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_LLM_MODELS"
    const val V1_ADMIN_LLM_MODEL_RESET = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_LLM_MODEL_RESET"
    const val V1_ADMIN_LLM_MODEL_PROBE = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_LLM_MODEL_PROBE"
    const val V1_ADMIN_AI_KEYWORD_EXPANSIONS = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_AI_KEYWORD_EXPANSIONS"
    const val V1_ADMIN_AI_OUTBOXES = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_AI_OUTBOXES"
    const val V1_ADMIN_AI_OUTBOX_RECOVER = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_AI_OUTBOX_RECOVER"
    const val V1_ADMIN_AI_STORY_SUMMARIES = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_AI_STORY_SUMMARIES"
    const val V1_ADMIN_AI_STORY_SUMMARY_RUN = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_AI_STORY_SUMMARY_RUN"
    const val V1_ADMIN_AI_STORY_QUARANTINES = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_AI_STORY_QUARANTINES"
    const val V1_ADMIN_AI_STORY_QUARANTINE_RELEASE =
        "${ApiVersions.V1_PATH_PREFIX}$ADMIN_AI_STORY_QUARANTINE_RELEASE"
}
