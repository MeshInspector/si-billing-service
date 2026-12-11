package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.billingservice.entity.ProductType
import java.math.BigDecimal

@Serdeable
@Introspected
data class PlanCodeListResponse(
    val items: List<PlanCodeItem>,
    val totalCount: Long,
)

@Serdeable
@Introspected
data class PlanCodeItem(
    val code: String,
    val name: String,
    val productType: ProductType,
    val creditsAmount: BigDecimal,
)
