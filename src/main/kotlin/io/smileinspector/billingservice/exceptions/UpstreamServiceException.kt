package io.smileinspector.billingservice.exceptions

class UpstreamServiceException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
