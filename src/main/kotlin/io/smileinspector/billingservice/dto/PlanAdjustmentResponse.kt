package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.billingservice.entity.BillingPlanStatus
import java.math.BigDecimal
import java.util.UUID

@Serdeable
@Introspected
data class PlanAdjustmentResponse(
    val accountUid: UUID,
    val planCode: String?,
    val planStatus: BillingPlanStatus,
    val creditsGranted: BigDecimal,
    val balanceBefore: BigDecimal,
    val balanceAfter: BigDecimal,
)
