package io.smileinspector.billingservice.dto

import com.fasterxml.jackson.annotation.JsonInclude
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingPlanStatus
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@JsonInclude(JsonInclude.Include.ALWAYS)
data class AccountBillingSnapshotMessage(
    val accountUid: UUID,
    val planCode: String?,
    val planName: String?,
    val planExpiryDate: OffsetDateTime?,
    val billingPlanStatus: BillingPlanStatus,
    val accessStatus: AccessStatus,
    val lastPaymentStatus: PaymentStatus?,
    val balanceSnapshot: BigDecimal,
    val canPerformBillableOperations: Boolean,
    val updatedAt: OffsetDateTime,
)