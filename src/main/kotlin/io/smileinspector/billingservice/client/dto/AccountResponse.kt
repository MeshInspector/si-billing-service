package io.smileinspector.billingservice.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

@Serdeable
@Introspected
data class AccountResponse(
    val uid: UUID,
    val accountName: String,
    val parentAccountUid: UUID? = null,
)
