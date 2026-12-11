package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@Introspected
data class ClientSpendSummaryResponse(
    val clientsCount: Int,
    val activeClientsCount: Int,
    val totalSpent: BigDecimal,
    val totalToppedUp: BigDecimal,
    val totalBalance: BigDecimal,
    val spentLast7Days: BigDecimal,
    val spentLast30Days: BigDecimal,
    val clients: List<ClientSpendItem>,
)

@Serdeable
@Introspected
data class ClientSpendItem(
    val accountUid: UUID,
    val accountName: String,
    val currentBalance: BigDecimal,
    val totalSpent: BigDecimal,
    val totalToppedUp: BigDecimal,
    val spentLast7Days: BigDecimal,
    val spentLast30Days: BigDecimal,
    val lastActivityAt: OffsetDateTime?,
)
