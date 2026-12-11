package io.smileinspector.billingservice.entity

import io.micronaut.data.annotation.DateCreated
import io.micronaut.data.annotation.DateUpdated
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.billingservice.entity.LocalManagedPlans.UNLIMITED_PLAN_CODES
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity("billing_account")
data class BillingAccount(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.IDENTITY)
    val id: Long? = null,
    @field:MappedProperty("account_uid")
    val accountUid: UUID,
    @field:MappedProperty("chargebee_customer_id")
    val chargebeeCustomerId: String? = null,
    @field:MappedProperty("current_balance")
    val currentBalance: BigDecimal = BigDecimal.ZERO,
    @field:MappedProperty("current_plan_code")
    val currentPlanCode: String = LocalManagedPlans.PAY_AS_YOU_GO,
    @field:MappedProperty("current_plan_status")
    val currentPlanStatus: BillingPlanStatus = BillingPlanStatus.INACTIVE,
    @field:MappedProperty("access_status")
    val accessStatus: AccessStatus = AccessStatus.INACTIVE,
    @field:MappedProperty("last_payment_status")
    val lastPaymentStatus: PaymentStatus? = null,
    @field:MappedProperty("billing_currency_code")
    val billingCurrencyCode: String? = null,
    @field:DateCreated
    @field:MappedProperty("created_at")
    val createdAt: OffsetDateTime? = null,
    @field:DateUpdated
    @field:MappedProperty("updated_at")
    val updatedAt: OffsetDateTime? = null
)

val BillingAccount.canPerformBillableOperations: Boolean
    get() = accessStatus == AccessStatus.ACTIVE &&
        (currentPlanCode in UNLIMITED_PLAN_CODES || currentBalance >= BigDecimal.ZERO)
