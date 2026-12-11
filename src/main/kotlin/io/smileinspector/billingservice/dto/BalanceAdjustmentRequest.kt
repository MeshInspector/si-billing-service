package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.util.UUID

@Serdeable
@Introspected
data class BalanceAdjustmentRequest(
    @field:NotNull val accountUid: UUID,
    @field:NotNull
    @field:Digits(integer = 12, fraction = 2)
    @field:DecimalMin("-1000000000")
    @field:DecimalMax("1000000000")
    val amount: BigDecimal,
    @field:NotBlank @field:Size(max = 500) val reason: String,
    @field:NotBlank @field:Size(max = 255) val idempotencyKey: String,
)
