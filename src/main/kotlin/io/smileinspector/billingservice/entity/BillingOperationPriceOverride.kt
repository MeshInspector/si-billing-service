package io.smileinspector.billingservice.entity

import io.micronaut.data.annotation.DateCreated
import io.micronaut.data.annotation.DateUpdated
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import java.math.BigDecimal
import java.time.OffsetDateTime

@Serdeable
@MappedEntity("billing_operation_price_override")
data class BillingOperationPriceOverride(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.IDENTITY)
    val id: Long? = null,
    @field:MappedProperty("billing_account_id")
    val billingAccountId: Long,
    @field:MappedProperty("operation_code")
    val operationCode: String,
    @field:MappedProperty("credits_cost")
    val creditsCost: BigDecimal,
    @field:DateCreated
    @field:MappedProperty("created_at")
    val createdAt: OffsetDateTime? = null,
    @field:DateUpdated
    @field:MappedProperty("updated_at")
    val updatedAt: OffsetDateTime? = null
)
