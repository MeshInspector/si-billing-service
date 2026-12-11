package io.smileinspector.billingservice.client.dto

import io.micronaut.serde.annotation.Serdeable

@Serdeable
data class ChargebeePortalSessionResponse(
    val portal_session: PortalSessionDto? = null,
)

@Serdeable
data class PortalSessionDto(
    val id: String,
    val access_url: String,
)
