package me.rgunny.kachi.collector.adapter.inbound.web

/**
 * collector-service HTTP API Path Contract.
 *
 * Controller mapping은 리소스 경로만 선언하고, API version prefix는 ApiVersionConfig에서 붙인다.
 */
object ApiPaths {
    const val ADMIN_ANY = "/admin/**"
    const val ADMIN_COLLECTIONS_NEWS = "/admin/collections/news"
    const val ADMIN_NEWS_PROVIDER_HEALTH = "/admin/providers/news/{source}/health"
    const val ADMIN_COLLECTOR_OUTBOXES = "/admin/collector/outboxes"
    const val ADMIN_COLLECTOR_OUTBOX_RECOVER = "/admin/collector/outboxes/{outboxId}/recover"

    const val V1_ADMIN_ANY = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_ANY"
    const val V1_ADMIN_COLLECTIONS_NEWS = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_COLLECTIONS_NEWS"
    const val V1_ADMIN_NEWS_PROVIDER_HEALTH = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_NEWS_PROVIDER_HEALTH"
    const val V1_ADMIN_COLLECTOR_OUTBOXES = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_COLLECTOR_OUTBOXES"
    const val V1_ADMIN_COLLECTOR_OUTBOX_RECOVER = "${ApiVersions.V1_PATH_PREFIX}$ADMIN_COLLECTOR_OUTBOX_RECOVER"
}
