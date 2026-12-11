package io.smileinspector.billingservice.dto

import io.smileinspector.billingservice.entity.BalanceSourceType

enum class ClientTransactionType(val sourceTypes: Set<BalanceSourceType>) {
    SPENDING(setOf(BalanceSourceType.USAGE, BalanceSourceType.USAGE_REFUND)),
    TOP_UP(BalanceSourceType.entries.toSet() - setOf(BalanceSourceType.USAGE, BalanceSourceType.USAGE_REFUND)),
}
