package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.math.BigDecimal

@Serdeable
@Introspected
data class PerformOperationResponse(
    val chargedCredits: BigDecimal,
    val balanceAfter: BigDecimal,
)
