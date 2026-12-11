package io.smileinspector.billingservice.client.dto

import io.micronaut.serde.annotation.Serdeable

@Serdeable
data class ChargebeeHostedPageResponse(
    val hosted_page: HostedPageDto? = null
)

@Serdeable
data class HostedPageDto(
    val id: String,
    val url: String
)
