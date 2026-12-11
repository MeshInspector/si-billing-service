package io.smileinspector.billingservice.exceptions

class ChargebeeApiException(
    message: String,
    val upstreamStatus: Int,
    val responseBody: String?,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
