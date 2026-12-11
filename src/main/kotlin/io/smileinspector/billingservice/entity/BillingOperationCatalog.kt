package io.smileinspector.billingservice.entity

import io.micronaut.data.annotation.DateCreated
import io.micronaut.data.annotation.DateUpdated
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import java.math.BigDecimal
import java.time.OffsetDateTime

@Serdeable
@MappedEntity("billing_operation_catalog")
data class BillingOperationCatalog(
    @field:Id
    @field:MappedProperty("operation_code")
    val operationCode: String,
    @field:MappedProperty("name")
    val name: String,
    @field:MappedProperty("default_credits_cost")
    val defaultCreditsCost: BigDecimal,
    @field:MappedProperty("is_active")
    val isActive: Boolean = true,
    @field:DateCreated
    @field:MappedProperty("created_at")
    val createdAt: OffsetDateTime? = null,
    @field:DateUpdated
    @field:MappedProperty("updated_at")
    val updatedAt: OffsetDateTime? = null
)
