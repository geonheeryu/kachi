package me.rgunny.kachi.user.adapter.inbound.web

/**
 * user-service HTTP API의 버전별 경로.
 */
object ApiPaths {
    /** 버전 접두사가 붙지 않는 표준 경로(RFC 8615). */
    const val JWKS = "/.well-known/jwks.json"

    const val ME = "/me"
    const val ME_ANY = "/me/**"
    const val ME_KEYWORDS = "/me/keywords"
    const val ME_KEYWORD = "/me/keywords/{subscriptionId}"
    const val ME_CHANNEL_BINDINGS = "/me/channel-bindings"
    const val ME_CHANNEL_BINDING = "/me/channel-bindings/{channel}"
    const val INTERNAL_ACTIVE_KEYWORDS = "/internal/keywords/active"
    const val INTERNAL_SUBSCRIPTION_RECIPIENTS_SEARCH = "/internal/subscriptions/recipients/search"
    const val INTERNAL_USERS = "/internal/users"
    const val INTERNAL_CHANNEL_BINDING = "/internal/users/{userId}/channel-bindings/{channel}"
    const val INTERNAL_TELEGRAM_LINK = "/internal/channel-bindings/telegram/link"
    const val INTERNAL_LOGIN_CODE_EXCHANGE = "/internal/auth/login-codes/exchange"
    const val INTERNAL_TOKEN_REFRESH = "/internal/auth/token/refresh"
    const val INTERNAL_LOGOUT = "/internal/auth/logout"
    const val INTERNAL_ADMIN_LOGIN = "/internal/auth/admin/login"
    const val INTERNAL_ADMIN_TOKEN_REFRESH = "/internal/auth/admin/token/refresh"
    const val INTERNAL_ADMIN_LOGOUT = "/internal/auth/admin/logout"
    const val INTERNAL_ANY = "/internal/**"

    const val V1_ME = "${ApiVersions.V1_PATH_PREFIX}$ME"
    const val V1_ME_KEYWORDS = "${ApiVersions.V1_PATH_PREFIX}$ME_KEYWORDS"
    const val V1_ME_KEYWORD = "${ApiVersions.V1_PATH_PREFIX}$ME_KEYWORD"
    const val V1_ME_CHANNEL_BINDINGS = "${ApiVersions.V1_PATH_PREFIX}$ME_CHANNEL_BINDINGS"
    const val V1_ME_CHANNEL_BINDING = "${ApiVersions.V1_PATH_PREFIX}$ME_CHANNEL_BINDING"
    const val V1_INTERNAL_ACTIVE_KEYWORDS = "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_ACTIVE_KEYWORDS"
    const val V1_INTERNAL_SUBSCRIPTION_RECIPIENTS_SEARCH =
        "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_SUBSCRIPTION_RECIPIENTS_SEARCH"
    const val V1_INTERNAL_USERS = "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_USERS"
    const val V1_INTERNAL_CHANNEL_BINDING = "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_CHANNEL_BINDING"
    const val V1_INTERNAL_TELEGRAM_LINK = "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_TELEGRAM_LINK"
    const val V1_INTERNAL_LOGIN_CODE_EXCHANGE = "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_LOGIN_CODE_EXCHANGE"
    const val V1_INTERNAL_TOKEN_REFRESH = "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_TOKEN_REFRESH"
    const val V1_INTERNAL_LOGOUT = "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_LOGOUT"
    const val V1_INTERNAL_ADMIN_LOGIN = "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_ADMIN_LOGIN"
    const val V1_INTERNAL_ADMIN_TOKEN_REFRESH = "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_ADMIN_TOKEN_REFRESH"
    const val V1_INTERNAL_ADMIN_LOGOUT = "${ApiVersions.V1_PATH_PREFIX}$INTERNAL_ADMIN_LOGOUT"
    const val ALL_VERSIONS_ME_ANY = "${ApiVersions.PATH_ROOT}*$ME_ANY"
    const val ALL_VERSIONS_INTERNAL_ANY = "${ApiVersions.PATH_ROOT}*$INTERNAL_ANY"
}
