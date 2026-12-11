package io.smileinspector.billingservice.dto

import io.micronaut.serde.annotation.Serdeable
import java.time.Instant

@Serdeable
data class HealthCheckResponse(
    val status: String = "UP",
    val message: String = "OK",
    val timestamp: String = Instant.now().toString(),
    val application: String = "billing-service"
)
