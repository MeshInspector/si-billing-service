package io.smileinspector.billingservice.dto

import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingPlanStatus
import java.math.BigDecimal
import java.util.UUID

@Serdeable
data class BillingProfileResponse(
    val accountUid: UUID,
    val chargebeeCustomerId: String?,
    val currentPlanCode: String,
    val currentPlanStatus: BillingPlanStatus,
    val accessStatus: AccessStatus,
    val lastPaymentStatus: PaymentStatus?,
    val currentBalance: BigDecimal,
    val canPerformBillableOperations: Boolean,
)
