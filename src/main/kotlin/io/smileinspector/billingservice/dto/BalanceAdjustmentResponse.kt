package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.math.BigDecimal
import java.util.UUID

@Serdeable
@Introspected
data class BalanceAdjustmentResponse(
    val accountUid: UUID,
    val amountApplied: BigDecimal,
    val balanceBefore: BigDecimal,
    val balanceAfter: BigDecimal,
)
