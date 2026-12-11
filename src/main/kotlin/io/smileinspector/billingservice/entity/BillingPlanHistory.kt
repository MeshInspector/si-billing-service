package io.smileinspector.billingservice.entity

import io.micronaut.data.annotation.DateCreated
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity("billing_plan_history")
data class BillingPlanHistory(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.IDENTITY)
    val id: Long? = null,
    @field:MappedProperty("billing_account_id")
    val billingAccountId: Long,
    @field:MappedProperty("billing_subscription_id")
    val billingSubscriptionId: Long? = null,
    @field:MappedProperty("plan_code")
    val planCode: String?,
    @field:MappedProperty("subscription_status")
    val subscriptionStatus: BillingPlanStatus,
    @field:MappedProperty("event_type")
    val eventType: PlanHistoryEventType,
    @field:MappedProperty("term_start")
    val termStart: OffsetDateTime? = null,
    @field:MappedProperty("term_end")
    val termEnd: OffsetDateTime? = null,
    @field:MappedProperty("source_ref")
    val sourceRef: String? = null,
    @field:MappedProperty("chargebee_event_id")
    val chargebeeEventId: String? = null,
    @field:MappedProperty("actor_user_uid")
    val actorUserUid: UUID? = null,
    @field:MappedProperty("idempotency_key")
    val idempotencyKey: String? = null,
    @field:DateCreated
    @field:MappedProperty("created_at")
    val createdAt: OffsetDateTime? = null
)
