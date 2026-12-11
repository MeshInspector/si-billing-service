package io.smileinspector.billingservice.dto

import io.micronaut.serde.annotation.Serdeable

@Serdeable
data class WebhookAckResponse(
    val status: String,
)
