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
import io.smileinspector.billingservice.dto.BillingProfileResponse
import io.smileinspector.billingservice.service.BillingProfileService
import io.smileinspector.billingservice.service.UserSecurityContext
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/v1/billing/profile")
@Tag(name = "Billing")
@OpenAPIGroup("public")
open class BillingProfileController(
    private val billingProfileService: BillingProfileService,
    private val userSecurityContext: UserSecurityContext,
) {

    @PermissionsAllowed(Permission.ACCOUNT_OWNER)
    @Get("/current")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    @BearerAuthOperation
    open suspend fun getCurrentProfile(): BillingProfileResponse =
        billingProfileService.getProfile(userSecurityContext.getAccountUid())
}
