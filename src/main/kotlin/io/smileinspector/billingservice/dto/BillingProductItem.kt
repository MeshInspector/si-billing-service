package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.billingservice.entity.GrantTrigger
import io.smileinspector.billingservice.entity.ProductType
import java.math.BigDecimal

@Serdeable
@Introspected
data class BillingProductItem(
    val code: String,
    val name: String,
    val creditsAmount: BigDecimal,
    val productType: ProductType,
    val mappings: List<ChargebeePriceMappingItem>,
)

@Serdeable
@Introspected
data class ChargebeePriceMappingItem(
    val chargebeeItemPriceId: String,
    val currencyCode: String,
    val grantTrigger: GrantTrigger,
)
