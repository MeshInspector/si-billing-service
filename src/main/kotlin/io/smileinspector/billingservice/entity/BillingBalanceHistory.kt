package io.smileinspector.billingservice.entity

import io.micronaut.data.annotation.DateCreated
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity("billing_balance_history")
data class BillingBalanceHistory(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.IDENTITY)
    val id: Long? = null,
    @field:MappedProperty("billing_account_id")
    val billingAccountId: Long,
    @field:MappedProperty("operation_type")
    val operationType: String,
    @field:MappedProperty("amount_delta")
    val amountDelta: BigDecimal,
    @field:MappedProperty("balance_before")
    val balanceBefore: BigDecimal,
    @field:MappedProperty("balance_after")
    val balanceAfter: BigDecimal,
    @field:MappedProperty("source_type")
    val sourceType: BalanceSourceType,
    @field:MappedProperty("source_ref")
    val sourceRef: String? = null,
    @field:MappedProperty("actor_user_uid")
    val actorUserUid: UUID? = null,
    @field:MappedProperty("product_code")
    val productCode: String? = null,
    @field:MappedProperty("idempotency_key")
    val idempotencyKey: String? = null,
    @field:MappedProperty("reverses_history_id")
    val reversesHistoryId: Long? = null,
    @field:MappedProperty("reason")
    val reason: String? = null,
    @field:DateCreated
    @field:MappedProperty("created_at")
    val createdAt: OffsetDateTime? = null
)
