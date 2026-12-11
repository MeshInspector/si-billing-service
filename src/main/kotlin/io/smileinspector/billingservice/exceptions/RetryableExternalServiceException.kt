package io.smileinspector.billingservice.exceptions

open class RetryableExternalServiceException(message: String? = null, cause: Throwable? = null): RuntimeException(message, cause)