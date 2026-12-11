package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.util.UUID

@Serdeable
@Introspected
data class ReverseOperationRequest(
    @field:NotNull val accountUid: UUID,
    @field:NotBlank @field:Size(max = 255) val idempotencyKey: String, // idempotencyKey of the original operation to reverse
)
