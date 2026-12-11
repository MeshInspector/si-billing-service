package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

data class ClientSpendSummary(
    val allTime: Map<UUID, ClientSpendAggregate>,
    val last7Days: Map<UUID, ClientSpendAggregate>,
    val last30Days: Map<UUID, ClientSpendAggregate>,
)

@Introspected
data class ClientSpendAggregate(
    val accountUid: UUID,
    val currentBalance: BigDecimal,
    val spent: BigDecimal,
    val toppedUp: BigDecimal,
    val lastActivityAt: OffsetDateTime?,
)