package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.math.BigDecimal
import java.util.UUID

@Serdeable
@Introspected
data class OperationPriceListResponse(
    val accountUid: UUID,
    val items: List<OperationPriceItem>,
)

@Serdeable
@Introspected
data class OperationPriceItem(
    val operationCode: String,
    val name: String,
    val defaultCreditsCost: BigDecimal,
    val overrideCreditsCost: BigDecimal?,
    val effectiveCreditsCost: BigDecimal,
)
