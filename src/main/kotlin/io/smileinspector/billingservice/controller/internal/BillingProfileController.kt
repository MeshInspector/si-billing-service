package io.smileinspector.billingservice.controller.internal

import io.micronaut.context.annotation.Value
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
import io.micronaut.http.annotation.QueryValue
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import io.smileinspector.billingservice.annotation.BearerAuthOperation
import io.smileinspector.billingservice.annotation.PermissionsAllowed
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.dto.BillingProfileResponse
import io.smileinspector.billingservice.dto.RefreshSnapshotRequest
import io.smileinspector.billingservice.dto.RefreshSnapshotResponse
import io.smileinspector.billingservice.service.AccessControlService
import io.smileinspector.billingservice.service.BillingProfileService
import io.smileinspector.billingservice.util.validateSecuredToken
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import java.util.UUID

@Controller("/v1/billing/profile")
@Tag(name = "Billing")
@OpenAPIGroup("private")
open class BillingProfileController(
    private val billingProfileService: BillingProfileService,
    private val accessControlService: AccessControlService,
    @Value("\${billing.internal-auth.token}") private val internalAuthToken: String,
) {
    private val authorizationInternalAuthHeader = "Bearer $internalAuthToken"

    @PermissionsAllowed(Permission.ROOT_ADMIN, Permission.MANAGE_SUB_ACCOUNTS)
    @Get("/{accountUid}")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    @BearerAuthOperation
    open suspend fun getProfile(
        @PathVariable accountUid: UUID,
    ): BillingProfileResponse {
        accessControlService.checkCanReadAccountBilling(accountUid)
        return billingProfileService.getProfile(accountUid)
    }

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Post("/refresh")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun refreshSnapshots(
        @Body @Valid request: RefreshSnapshotRequest,
    ): RefreshSnapshotResponse {
        request.accountUids.distinct().forEach { accessControlService.ensureAccountRegionAccessible(it) }
        return billingProfileService.refreshSnapshots(request.accountUids)
    }

    @Secured(SecurityRule.IS_ANONYMOUS)
    @Post("/{accountUid}")
    @Consumes(MediaType.ALL)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun createProfile(
        @Header("Authorization") authorization: String?,
        @PathVariable accountUid: UUID,
        @QueryValue(defaultValue = "true") initialGrant: Boolean,
    ): BillingProfileResponse {
        validateSecuredToken(authorization, authorizationInternalAuthHeader)
        return billingProfileService.createProfile(accountUid, initialGrant)
    }
}
