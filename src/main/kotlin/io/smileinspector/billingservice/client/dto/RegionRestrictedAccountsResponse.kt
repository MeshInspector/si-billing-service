package io.smileinspector.billingservice.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

@Serdeable
@Introspected
data class RegionRestrictedAccountsResponse(
    val accountUids: List<UUID>? = null,
)
