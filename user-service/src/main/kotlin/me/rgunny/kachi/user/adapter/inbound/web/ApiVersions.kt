package me.rgunny.kachi.user.adapter.inbound.web

object ApiVersions {
    const val PATH_ROOT = "/api/"
    const val PATH_PREFIX = "$PATH_ROOT{version}"
    const val V1 = "1"
    const val V1_PATH_PREFIX = "/api/v$V1"
}
