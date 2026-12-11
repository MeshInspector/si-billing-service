package io.smileinspector.billingservice.service

import io.micronaut.retry.annotation.Retryable
import io.smileinspector.billingservice.client.UsersApiClient
import io.smileinspector.billingservice.client.dto.PermissionsResponse
import io.smileinspector.billingservice.controller.getBodyOrThrow
import io.smileinspector.billingservice.exceptions.RetryableExternalServiceException
import jakarta.inject.Singleton

@Singleton
@Retryable(
    attempts = "3",
    delay = "100ms",
    includes = [RetryableExternalServiceException::class]
)
class UsersService(val usersApiClient: UsersApiClient) {

    suspend fun getUserInfo(bearerToken: String): PermissionsResponse {
        return usersApiClient.getUserInfo(bearerToken).getBodyOrThrow() ?: throw IllegalAccessException("Failed to fetch user info")
    }
}