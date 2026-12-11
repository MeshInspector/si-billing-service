package io.smileinspector.billingservice.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class AccountListResponse(
    val items: List<AccountResponse> = emptyList(),
)
