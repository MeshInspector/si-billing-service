package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class ClientTransactionListResponse(
    val items: List<ClientTransactionItem>,
    val totalCount: Long,
    val page: Int,
    val pageSize: Int,
) {
    companion object {
        fun from(page: Page<ClientTransactionItem>): ClientTransactionListResponse =
            ClientTransactionListResponse(
                items = page.content,
                totalCount = page.totalSize,
                page = page.pageable.number,
                pageSize = page.pageable.size,
            )

        fun empty(pageable: Pageable): ClientTransactionListResponse =
            ClientTransactionListResponse(
                items = emptyList(),
                totalCount = 0,
                page = pageable.number,
                pageSize = pageable.size,
            )
    }
}
