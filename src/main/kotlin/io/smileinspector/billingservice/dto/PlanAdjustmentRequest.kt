package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.util.UUID

@Serdeable
@Introspected
data class PlanAdjustmentRequest(
    @field:NotNull val accountUid: UUID,
    @field:NotBlank @field:Size(max = 100) val planCode: String,
    @field:NotNull val grantCatalogCredits: Boolean,
    @field:NotBlank @field:Size(max = 255) val idempotencyKey: String,
)
