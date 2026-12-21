package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal

@Serdeable
@Introspected
data class OperationPriceOverrideRequest(
    @field:NotNull
    @field:Digits(integer = 12, fraction = 2)
    @field:DecimalMin("0")
    @field:DecimalMax("1000000000")
    val creditsCost: BigDecimal,
)
