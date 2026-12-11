package io.smileinspector.billingservice.controller.external

import io.micronaut.data.model.Pageable
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.QueryValue
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.billingservice.annotation.BearerAuthOperation
import io.smileinspector.billingservice.annotation.PermissionsAllowed
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.dto.BalanceHistoryListResponse
import io.smileinspector.billingservice.service.BillingUsageService
import io.smileinspector.billingservice.service.UserSecurityContext
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

@Controller("/v1/billing/usage")
@Tag(name = "Billing")
@OpenAPIGroup("public")
open class BillingUsageController(
    private val billingUsageService: BillingUsageService,
    private val userSecurityContext: UserSecurityContext,
) {

    @PermissionsAllowed(Permission.CASES_READ)
    @Get("/")
    @Produces(MediaType.APPLICATION_JSON)
    @BearerAuthOperation
    open suspend fun listOperationsBySourceRef(
        @QueryValue @NotBlank @Size(max = 255) sourceReference: String, // Can be caseUid, can be job uid for AI Operations or something else
        pageable: Pageable,
    ): BalanceHistoryListResponse =
        billingUsageService.listOperationsBySourceRef(
            accountUid = userSecurityContext.getAccountUid(),
            sourceReference = sourceReference,
            pageable = pageable,
        )

    @PermissionsAllowed(Permission.ACCOUNT_OWNER)
    @Get("/account/current")
    @Produces(MediaType.APPLICATION_JSON)
    @BearerAuthOperation
    open suspend fun listOperationsForCurrentAccount(
        pageable: Pageable,
    ): BalanceHistoryListResponse =
        billingUsageService.listOperationsByAccountUid(
            accountUid = userSecurityContext.getAccountUid(),
            pageable = pageable,
        )
}
