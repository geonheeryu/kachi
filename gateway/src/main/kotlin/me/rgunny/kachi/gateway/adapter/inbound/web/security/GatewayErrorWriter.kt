package me.rgunny.kachi.gateway.adapter.inbound.web.security

import jakarta.servlet.http.HttpServletResponse
import me.rgunny.kachi.gateway.adapter.inbound.web.GatewayError
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

/**
 * Spring Security의 필터에서 [GatewayError]로 답하는 writer.
 */
@Component
class GatewayErrorWriter(
    private val objectMapper: ObjectMapper
) {

    fun write(response: HttpServletResponse, status: HttpStatus, error: GatewayError) {
        response.status = status.value()
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.outputStream.write(objectMapper.writeValueAsBytes(error.body))
    }
}
