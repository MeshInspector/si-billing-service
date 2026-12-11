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
import io.smileinspector.billingservice.dto.BillingProductListResponse
import io.smileinspector.billingservice.service.BillingProductCatalogService
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/v1/billing/products")
@Tag(name = "Billing")
@OpenAPIGroup("public")
open class BillingProductController(
    private val billingProductCatalogService: BillingProductCatalogService,
) {

    @PermissionsAllowed(Permission.ACCOUNT_OWNER, Permission.ROOT_ADMIN)
    @Get
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    @BearerAuthOperation
    open suspend fun listProducts(): BillingProductListResponse =
        billingProductCatalogService.list()
}
