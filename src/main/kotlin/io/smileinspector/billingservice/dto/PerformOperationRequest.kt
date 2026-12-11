package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

@Serdeable
@Introspected
data class PerformOperationRequest(
    @field:NotBlank @field:Size(max = 50) val operationCode: String, // ex. caseExport:veneer, aiSegmentation
    // 247 not 255 — leaves 8 chars for the "reverse:" prefix when deriving the reversal row's idempotency key.
    @field:NotBlank @field:Size(max = 247) val idempotencyKey: String,
    @field:Size(max = 255) val sourceReference: String? = null // caseUid or jobUid from AI operations
)
