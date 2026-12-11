package io.smileinspector.billingservice.dto

import io.micronaut.serde.annotation.Serdeable

@Serdeable
data class CheckoutResponse(
    val checkoutUrl: String,
)