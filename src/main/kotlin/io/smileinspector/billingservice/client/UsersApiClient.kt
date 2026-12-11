package io.smileinspector.billingservice.client

import io.micronaut.http.HttpHeaders
import io.micronaut.http.HttpResponse
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Header
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.retry.annotation.Retryable
import io.smileinspector.billingservice.client.dto.AccountListResponse
import io.smileinspector.billingservice.client.dto.AccountResponse
import io.smileinspector.billingservice.client.dto.PermissionsResponse
import io.smileinspector.billingservice.client.dto.RegionRestrictedAccountsResponse
import io.smileinspector.billingservice.client.dto.UserUidsRequest
import io.smileinspector.billingservice.client.dto.UserUidsResponse
import java.util.UUID

@Client(id = "users-api")
@Retryable(attempts = "3", delay = "100ms")
interface UsersApiClient {
    @Get(value = "/v1/users/current/permissions")
    suspend fun getUserInfo(
        @Header(HttpHeaders.AUTHORIZATION) bearer: String
    ): HttpResponse<PermissionsResponse>

    @Post(value = "/v1/users/by-uids")
    suspend fun getUsersByUids(@Body request: UserUidsRequest): UserUidsResponse

    @Retryable(attempts = "3", delay = "100ms", excludes = [HttpClientResponseException::class])
    @Get(value = "/v1/accounts/{accountUid}")
    suspend fun getAccount(@PathVariable accountUid: UUID): AccountResponse

    @Retryable(attempts = "3", delay = "100ms", excludes = [HttpClientResponseException::class])
    @Get(value = "/v1/accounts/current/sub-accounts")
    suspend fun listCurrentSubAccounts(): AccountListResponse

    @Get(value = "/v1/accounts/region-restricted")
    suspend fun getRegionRestrictedAccounts(): RegionRestrictedAccountsResponse
}
