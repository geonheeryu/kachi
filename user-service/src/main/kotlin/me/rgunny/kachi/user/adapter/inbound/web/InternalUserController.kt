package me.rgunny.kachi.user.adapter.inbound.web

import me.rgunny.kachi.user.adapter.inbound.web.dto.RecipientRole
import me.rgunny.kachi.user.adapter.inbound.web.dto.UserChannelsResponse
import me.rgunny.kachi.user.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.user.application.port.inbound.internal.FindAdminChannelsUseCase
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 사용자 internal API.
 */
@RestController
class InternalUserController(
    private val findAdminChannelsUseCase: FindAdminChannelsUseCase
) {

    @GetMapping(ApiPaths.INTERNAL_USERS, version = ApiVersions.V1)
    fun findUsersByRole(
        @RequestParam role: RecipientRole
    ): ResponseEntity<ApiResponse<List<UserChannelsResponse>>> {
        val response = when (role) {
            RecipientRole.ADMIN -> listOfNotNull(findAdminChannelsUseCase.findAdminChannels())
        }.map(UserChannelsResponse::from)

        return ResponseEntity.ok(ApiResponse.success(response))
    }
}
