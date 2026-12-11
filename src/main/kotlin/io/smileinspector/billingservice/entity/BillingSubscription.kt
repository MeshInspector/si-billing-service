package io.smileinspector.billingservice.entity

import io.micronaut.data.annotation.DateCreated
import io.micronaut.data.annotation.DateUpdated
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime

@Serdeable
@MappedEntity("billing_subscription")
data class BillingSubscription(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.IDENTITY)
    val id: Long? = null,
    @field:MappedProperty("billing_account_id")
    val billingAccountId: Long,
    @field:MappedProperty("chargebee_subscription_id")
    val chargebeeSubscriptionId: String,
    @field:MappedProperty("plan_code")
    val planCode: String,
    @field:MappedProperty("status")
    val status: BillingPlanStatus,
    @field:MappedProperty("current_term_start")
    val currentTermStart: OffsetDateTime? = null,
    @field:MappedProperty("current_term_end")
    val currentTermEnd: OffsetDateTime? = null,
    @field:MappedProperty("cancelled_at")
    val cancelledAt: OffsetDateTime? = null,
    @field:DateCreated
    @field:MappedProperty("created_at")
    val createdAt: OffsetDateTime? = null,
    @field:DateUpdated
    @field:MappedProperty("updated_at")
    val updatedAt: OffsetDateTime? = null
)
