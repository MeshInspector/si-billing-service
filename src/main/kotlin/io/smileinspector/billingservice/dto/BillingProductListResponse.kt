package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class BillingProductListResponse(
    val plans: List<BillingProductItem>,
    val topups: List<BillingProductItem>,
)
