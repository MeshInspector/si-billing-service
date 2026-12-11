package io.smileinspector.billingservice.controller.external

import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.billingservice.annotation.BearerAuthOperation
import io.smileinspector.billingservice.annotation.PermissionsAllowed
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.dto.BillingPortalLinkResponse
import io.smileinspector.billingservice.service.ChargebeePortalService
import io.smileinspector.billingservice.service.UserSecurityContext
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/v1/billing/portal")
@Tag(name = "Billing")
@OpenAPIGroup("public")
open class BillingPortalController(
    private val chargebeePortalService: ChargebeePortalService,
    private val userSecurityContext: UserSecurityContext,
) {

    @PermissionsAllowed(Permission.ACCOUNT_OWNER)
    @Get("/current")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    @BearerAuthOperation
    open suspend fun getCurrentPortalLink(): BillingPortalLinkResponse {
        val accountUid = userSecurityContext.getAccountUid()
        val portalUrl = chargebeePortalService.createPortalSession(accountUid)
        return BillingPortalLinkResponse(portalUrl = portalUrl)
    }
}
