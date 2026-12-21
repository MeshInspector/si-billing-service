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
import io.smileinspector.billingservice.dto.OperationPriceListResponse
import io.smileinspector.billingservice.service.OperationPriceService
import io.smileinspector.billingservice.service.UserSecurityContext
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/v1/billing/operation-prices")
@Tag(name = "Billing")
@OpenAPIGroup("public")
open class CurrentOperationPriceController(
    private val operationPriceService: OperationPriceService,
    private val userSecurityContext: UserSecurityContext,
) {

    @PermissionsAllowed(Permission.ACCOUNT_OWNER, Permission.ROOT_ADMIN)
    @Get("/current")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    @BearerAuthOperation
    open suspend fun listCurrent(): OperationPriceListResponse =
        operationPriceService.list(userSecurityContext.getAccountUid())
}
