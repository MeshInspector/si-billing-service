package io.smileinspector.billingservice.service

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.http.client.exceptions.HttpClientException
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.smileinspector.billingservice.client.UsersApiClient
import io.smileinspector.billingservice.client.dto.AccountResponse
import io.smileinspector.billingservice.exceptions.UpstreamServiceException
import jakarta.inject.Singleton

private val logger = KotlinLogging.logger {}

@Singleton
open class SubAccountService(
    private val usersApiClient: UsersApiClient,
) {

    open suspend fun findCurrentSubAccounts(): List<AccountResponse> =
        try {
            usersApiClient.listCurrentSubAccounts().items
        } catch (e: HttpClientResponseException) {
            logger.error { "UMS refused to list sub-accounts: ${e.status} ${e.response.getBody(String::class.java).orElse(null)}" }
            throw UpstreamServiceException("Failed to load client accounts (upstream status ${e.status.code})", e)
        } catch (e: HttpClientException) {
            logger.error(e) { "UMS is unreachable while listing sub-accounts" }
            throw UpstreamServiceException("Failed to load client accounts (upstream unreachable)", e)
        }
}
