package io.smileinspector.billingservice.controller.internal

import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Delete
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Put
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.billingservice.annotation.PermissionsAllowed
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.dto.OperationPriceListResponse
import io.smileinspector.billingservice.dto.OperationPriceOverrideRequest
import io.smileinspector.billingservice.service.AccessControlService
import io.smileinspector.billingservice.service.OperationPriceService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import java.util.UUID

@Controller("/v1/billing/operation-prices")
@Tag(name = "Billing")
@OpenAPIGroup("private")
open class OperationPriceController(
    private val operationPriceService: OperationPriceService,
    private val accessControlService: AccessControlService,
) {

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Get("/{accountUid}")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun list(@PathVariable accountUid: UUID): OperationPriceListResponse {
        accessControlService.ensureAccountRegionAccessible(accountUid)
        return operationPriceService.list(accountUid)
    }

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Put("/{accountUid}/{operationCode}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun setOverride(
        @PathVariable accountUid: UUID,
        @PathVariable operationCode: String,
        @Body @Valid request: OperationPriceOverrideRequest,
    ): OperationPriceListResponse {
        accessControlService.ensureAccountRegionAccessible(accountUid)
        return operationPriceService.setOverride(accountUid, operationCode, request.creditsCost)
    }

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Delete("/{accountUid}/{operationCode}")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun removeOverride(
        @PathVariable accountUid: UUID,
        @PathVariable operationCode: String,
    ): OperationPriceListResponse {
        accessControlService.ensureAccountRegionAccessible(accountUid)
        return operationPriceService.removeOverride(accountUid, operationCode)
    }
}
