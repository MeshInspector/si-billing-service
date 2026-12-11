package io.smileinspector.billingservice.client.dto

import io.micronaut.serde.annotation.Serdeable

@Serdeable
data class ChargebeeErrorResponse(
    val api_error_code: String? = null,
)
