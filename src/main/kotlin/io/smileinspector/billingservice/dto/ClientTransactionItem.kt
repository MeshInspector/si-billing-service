package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.billingservice.entity.BalanceSourceType
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@Introspected
data class ClientTransactionItem(
    val id: Long,
    val accountUid: UUID,
    val accountName: String,
    val operationType: String,
    val sourceType: BalanceSourceType,
    val amountDelta: BigDecimal,
    val balanceBefore: BigDecimal,
    val balanceAfter: BigDecimal,
    val sourceRef: String?,
    val actorUserUid: UUID?,
    val actorUserName: String?,
    val reason: String?,
    val createdAt: OffsetDateTime,
)
