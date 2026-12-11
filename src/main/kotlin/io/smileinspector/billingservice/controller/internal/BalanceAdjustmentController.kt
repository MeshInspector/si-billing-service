package io.smileinspector.billingservice.controller.internal

import io.micronaut.context.annotation.Value
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.billingservice.annotation.PermissionsAllowed
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.dto.BalanceAdjustmentRequest
import io.smileinspector.billingservice.dto.BalanceAdjustmentResponse
import io.smileinspector.billingservice.service.AccessControlService
import io.smileinspector.billingservice.service.BalanceAdjustmentService
import io.smileinspector.billingservice.service.UserSecurityContext
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import java.math.BigDecimal

@Controller("/v1/billing/balance")
@Tag(name = "Billing")
@OpenAPIGroup("private")
open class BalanceAdjustmentController(
    private val balanceAdjustmentService: BalanceAdjustmentService,
    private val userSecurityContext: UserSecurityContext,
    private val accessControlService: AccessControlService,
    @Value("\${billing.sub-account.max-balance}") private val subAccountMaxBalance: BigDecimal,
) {

    @PermissionsAllowed(Permission.ROOT_ADMIN, Permission.MANAGE_SUB_ACCOUNTS)
    @Post("/adjustments")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun adjust(
        @Body @Valid request: BalanceAdjustmentRequest,
    ): BalanceAdjustmentResponse {
        val maxBalance = if (accessControlService.hasRootPermission()) {
            accessControlService.ensureAccountRegionAccessible(request.accountUid)
            null
        } else {
            accessControlService.checkCanAdjustSubAccountBalance(request.accountUid)
            subAccountMaxBalance
        }
        return balanceAdjustmentService.adjust(
            accountUid = request.accountUid,
            actorUserUid = userSecurityContext.getCurrentUserUid(),
            amount = request.amount,
            reason = request.reason,
            idempotencyKey = request.idempotencyKey,
            maxBalance = maxBalance,
        )
    }
}
