package io.smileinspector.billingservice.controller.internal

import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.billingservice.annotation.PermissionsAllowed
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.dto.PlanAdjustmentRequest
import io.smileinspector.billingservice.dto.PlanAdjustmentResponse
import io.smileinspector.billingservice.dto.PlanCodeListResponse
import io.smileinspector.billingservice.service.AccessControlService
import io.smileinspector.billingservice.service.BillingProductCatalogService
import io.smileinspector.billingservice.service.PlanAdjustmentService
import io.smileinspector.billingservice.service.UserSecurityContext
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid

@Controller("/v1/billing/plan")
@Tag(name = "Billing")
@OpenAPIGroup("private")
open class PlanAdjustmentController(
    private val planAdjustmentService: PlanAdjustmentService,
    private val billingProductCatalogService: BillingProductCatalogService,
    private val userSecurityContext: UserSecurityContext,
    private val accessControlService: AccessControlService,
) {

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Get("/codes")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun listAdminManagedPlanCodes(): PlanCodeListResponse =
        billingProductCatalogService.listAdminManagedPlans()

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Post("/adjustments")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun adjust(
        @Body @Valid request: PlanAdjustmentRequest,
    ): PlanAdjustmentResponse {
        accessControlService.ensureAccountRegionAccessible(request.accountUid)
        return planAdjustmentService.adjust(
            accountUid = request.accountUid,
            actorUserUid = userSecurityContext.getCurrentUserUid(),
            planCode = request.planCode,
            grantCatalogCredits = request.grantCatalogCredits,
            idempotencyKey = request.idempotencyKey,
        )
    }
}
