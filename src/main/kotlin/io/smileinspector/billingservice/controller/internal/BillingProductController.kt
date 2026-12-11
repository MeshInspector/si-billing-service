package io.smileinspector.billingservice.controller.internal

import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Delete
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.billingservice.annotation.PermissionsAllowed
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.dto.BillingProductItem
import io.smileinspector.billingservice.dto.CreateBillingProductRequest
import io.smileinspector.billingservice.service.BillingProductCatalogService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid

@Controller("/v1/billing/products")
@Tag(name = "Billing")
@OpenAPIGroup("private")
open class BillingProductController(
    private val billingProductCatalogService: BillingProductCatalogService,
) {

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Post
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.CREATED)
    open suspend fun create(
        @Body @Valid request: CreateBillingProductRequest,
    ): BillingProductItem = billingProductCatalogService.create(request)

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Delete("/{code}")
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun delete(@PathVariable code: String) {
        billingProductCatalogService.softDelete(code)
    }
}
