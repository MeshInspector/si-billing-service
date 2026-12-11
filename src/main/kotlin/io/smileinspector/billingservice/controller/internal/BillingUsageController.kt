package io.smileinspector.billingservice.controller.internal

import io.micronaut.context.annotation.Value
import io.micronaut.data.model.Pageable
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Header
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import io.smileinspector.billingservice.annotation.BearerAuthOperation
import io.smileinspector.billingservice.annotation.PermissionsAllowed
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.dto.BalanceHistoryListResponse
import io.smileinspector.billingservice.dto.PerformOperationRequest
import io.smileinspector.billingservice.dto.PerformOperationResponse
import io.smileinspector.billingservice.dto.ReverseOperationRequest
import io.smileinspector.billingservice.dto.ReverseOperationResponse
import io.smileinspector.billingservice.service.AccessControlService
import io.smileinspector.billingservice.service.BillingUsageService
import io.smileinspector.billingservice.service.UserSecurityContext
import io.smileinspector.billingservice.util.validateSecuredToken
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import java.util.UUID

@Controller("/v1/billing/usage")
@Tag(name = "Billing")
@OpenAPIGroup("private")
open class BillingUsageController(
    private val billingUsageService: BillingUsageService,
    private val userSecurityContext: UserSecurityContext,
    private val accessControlService: AccessControlService,
    @Value("\${billing.reverse.token}") private val reverseToken: String,
) {
    @PermissionsAllowed(SecurityRule.IS_AUTHENTICATED)
    @Post("/")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun performOperation(
        @Body @Valid request: PerformOperationRequest
    ): PerformOperationResponse =
        billingUsageService.performOperation(
            accountUid = userSecurityContext.getAccountUid(),
            actorUserUid = userSecurityContext.getCurrentUserUid(),
            operationCode = request.operationCode,
            idempotencyKey = request.idempotencyKey,
            sourceReference = request.sourceReference,
        )

    @Secured(SecurityRule.IS_ANONYMOUS)
    @Post("/reverse")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun reverseOperation(
        @Header("Authorization") authorization: String?,
        @Body @Valid request: ReverseOperationRequest,
    ): ReverseOperationResponse {
        validateSecuredToken(authorization, reverseToken)
        return billingUsageService.reverseOperation(
            accountUid = request.accountUid,
            originalIdempotencyKey = request.idempotencyKey,
        )
    }

    @PermissionsAllowed(Permission.ROOT_ADMIN, Permission.MANAGE_SUB_ACCOUNTS)
    @Get("/{accountUid}")
    @Produces(MediaType.APPLICATION_JSON)
    @BearerAuthOperation
    open suspend fun listOperationsByAccountUid(
        @PathVariable accountUid: UUID,
        pageable: Pageable,
    ): BalanceHistoryListResponse {
        accessControlService.checkCanReadAccountBilling(accountUid)
        return billingUsageService.listOperationsByAccountUid(
            accountUid = accountUid,
            pageable = pageable,
        )
    }
}
