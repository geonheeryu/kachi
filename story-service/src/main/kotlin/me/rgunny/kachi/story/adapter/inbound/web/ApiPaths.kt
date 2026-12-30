package me.rgunny.kachi.story.adapter.inbound.web

/**
 * story-service HTTP API Path Contract.
 *
 * Controller mapping은 리소스 경로만 선언하고, API version prefix는 ApiVersionConfig에서 붙인다.
 */
object ApiPaths {
    const val ADMIN_ANY = "/admin/**"
    const val ADMIN_STORIES = "/admin/stories"
    const val ADMIN_STORY = "/admin/stories/{storyId}"
    const val ADMIN_STORY_MERGE = "/admin/stories/{storyId}/merge/{mergedStoryId}"
    const val ADMIN_STORY_SPLIT = "/admin/stories/{storyId}/split"
    const val ADMIN_STORY_INDEX_REBUILD = "/admin/story-index/rebuild"
    const val ADMIN_STORY_OUTBOXES = "/admin/story-outboxes"
    const val ADMIN_STORY_OUTBOX_RECOVER = "/admin/story-outboxes/{outboxId}/recover"

    const val V1_ADMIN_ANY = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_ANY"
    const val V1_ADMIN_STORIES = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_STORIES"
    const val V1_ADMIN_STORY = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_STORY"
    const val V1_ADMIN_STORY_MERGE = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_STORY_MERGE"
    const val V1_ADMIN_STORY_SPLIT = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_STORY_SPLIT"
    const val V1_ADMIN_STORY_INDEX_REBUILD = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_STORY_INDEX_REBUILD"
    const val V1_ADMIN_STORY_OUTBOXES = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_STORY_OUTBOXES"
    const val V1_ADMIN_STORY_OUTBOX_RECOVER = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_STORY_OUTBOX_RECOVER"
}
