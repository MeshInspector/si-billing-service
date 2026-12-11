package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

@Serdeable
@Introspected
data class RefreshSnapshotResponse(
    val requested: Int,
    val published: Int,
    val notFound: List<UUID>,
)
