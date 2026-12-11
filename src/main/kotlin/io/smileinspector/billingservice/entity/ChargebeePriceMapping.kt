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
@MappedEntity("chargebee_price_mapping")
data class ChargebeePriceMapping(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.IDENTITY)
    val id: Long? = null,
    @field:MappedProperty("chargebee_item_price_id")
    val chargebeeItemPriceId: String,
    @field:MappedProperty("internal_product_code")
    val internalProductCode: String,
    @field:MappedProperty("grant_trigger")
    val grantTrigger: GrantTrigger,
    @field:MappedProperty("currency_code")
    val currencyCode: String = "USD",
    @field:MappedProperty("is_active")
    val isActive: Boolean = true,
    @field:DateCreated
    @field:MappedProperty("created_at")
    val createdAt: OffsetDateTime? = null,
    @field:DateUpdated
    @field:MappedProperty("updated_at")
    val updatedAt: OffsetDateTime? = null
)
