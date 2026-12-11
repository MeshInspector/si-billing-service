package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.model.Page
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class BalanceHistoryListResponse(
    val items: List<BalanceHistoryItem>,
    val totalCount: Long,
    val page: Int,
    val pageSize: Int,
) {
    companion object {
        fun from(page: Page<BalanceHistoryItem>): BalanceHistoryListResponse =
            BalanceHistoryListResponse(
                items = page.content,
                totalCount = page.totalSize,
                page = page.pageable.number,
                pageSize = page.pageable.size,
            )
    }
}
