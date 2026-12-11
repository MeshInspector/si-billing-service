package io.smileinspector.billingservice.controller.internal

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
import io.smileinspector.billingservice.dto.ClientSpendSummaryResponse
import io.smileinspector.billingservice.dto.ClientTransactionListResponse
import io.smileinspector.billingservice.dto.ClientTransactionType
import io.smileinspector.billingservice.service.ClientSpendService
import io.swagger.v3.oas.annotations.tags.Tag
import java.util.UUID

@Controller("/v1/billing/clients")
@Tag(name = "Billing")
@OpenAPIGroup("private")
open class ClientSpendController(
    private val clientSpendService: ClientSpendService,
) {

    @PermissionsAllowed(Permission.MANAGE_SUB_ACCOUNTS)
    @Get("/summary")
    @Produces(MediaType.APPLICATION_JSON)
    @BearerAuthOperation
    open suspend fun getSummary(): ClientSpendSummaryResponse =
        clientSpendService.getSummary()

    @PermissionsAllowed(Permission.MANAGE_SUB_ACCOUNTS)
    @Get("/transactions")
    @Produces(MediaType.APPLICATION_JSON)
    @BearerAuthOperation
    open suspend fun listTransactions(
        @QueryValue accountUid: UUID?,
        @QueryValue transactionType: ClientTransactionType?,
        pageable: Pageable,
    ): ClientTransactionListResponse =
        clientSpendService.listTransactions(
            accountUid = accountUid,
            transactionType = transactionType,
            pageable = pageable,
        )
}
