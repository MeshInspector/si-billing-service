package io.smileinspector.billingservice.entity

import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import java.math.BigDecimal

@Serdeable
@MappedEntity("billing_product_catalog")
data class BillingProductCatalog(
    @field:Id
    @field:MappedProperty("code")
    val code: String,
    @field:MappedProperty("name")
    val name: String,
    @field:MappedProperty("credits_amount")
    val creditsAmount: BigDecimal,
    @field:MappedProperty("product_type")
    val productType: ProductType,
    @field:MappedProperty("is_active")
    val isActive: Boolean = true
)
