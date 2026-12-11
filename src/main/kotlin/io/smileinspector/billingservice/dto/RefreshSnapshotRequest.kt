package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import java.util.UUID

@Serdeable
@Introspected
data class RefreshSnapshotRequest(
    @field:NotEmpty
    @field:Size(max = 100)
    val accountUids: List<UUID>,
)
