package io.smileinspector.billingservice.controller

import io.micronaut.http.HttpResponse
import io.smileinspector.billingservice.exceptions.RetryableExternalServiceException

fun <T> HttpResponse<T>.getBodyOrThrow(): T? {
    val status = this.status
    if (status.code in 200..299) {
        return this.body() ?: throw RuntimeException("Client API returned empty body")
    }
    if (status.code >= 500) {
        throw RetryableExternalServiceException("Client API retryable failure: $status")
    }
    if (status.code == 404) {
        return null
    }
    throw RuntimeException("Client API returned non-retryable status: $status")
}
