package io.smileinspector.billingservice.controller.external

import io.micronaut.context.annotation.Value
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Header
import io.micronaut.http.annotation.Post
import io.micronaut.http.exceptions.HttpStatusException
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import io.smileinspector.billingservice.dto.WebhookAckResponse
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.service.ChargebeeWebhookService
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

@Controller("/v1/billing-integrations/chargebee")
@Secured(SecurityRule.IS_ANONYMOUS)
class ChargebeeWebhookController(
    private val chargebeeWebhookService: ChargebeeWebhookService,
    @Value("\${chargebee.webhook.username}") private val webhookUsername: String,
    @Value("\${chargebee.webhook.password}") private val webhookPassword: String
) {

    @Post("/callback")
    @Consumes(MediaType.APPLICATION_JSON)
    suspend fun handleWebhook(
        @Header("Authorization") authorization: String?,
        @Body payload: ChargebeeEventDto
    ): HttpResponse<WebhookAckResponse> {
        validateBasicAuth(authorization)
        chargebeeWebhookService.handle(payload)
        return HttpResponse.ok(WebhookAckResponse(status = "ok"))
    }

    private fun validateBasicAuth(authorization: String?) {
        if (authorization == null || !authorization.startsWith("Basic ")) {
            throw HttpStatusException(HttpStatus.UNAUTHORIZED, "Missing basic auth")
        }

        val decoded = try {
            String(
                Base64.getDecoder().decode(authorization.removePrefix("Basic ").trim()),
                StandardCharsets.UTF_8
            )
        } catch (_: IllegalArgumentException) {
            throw HttpStatusException(HttpStatus.UNAUTHORIZED, "Malformed basic auth")
        }
        // Timing attack prevention:
        val parts = decoded.split(":", limit = 2)
        val username = parts.getOrNull(0).orEmpty()
        val password = parts.getOrNull(1).orEmpty()

        val usernameOk = MessageDigest.isEqual(
            username.toByteArray(StandardCharsets.UTF_8),
            webhookUsername.toByteArray(StandardCharsets.UTF_8)
        )
        val passwordOk = MessageDigest.isEqual(
            password.toByteArray(StandardCharsets.UTF_8),
            webhookPassword.toByteArray(StandardCharsets.UTF_8)
        )
        if (!usernameOk || !passwordOk) {
            throw HttpStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials")
        }
    }
}
