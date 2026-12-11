package io.smileinspector.billingservice.repository

import io.micronaut.data.annotation.Query
import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingBalanceHistory

@JdbcRepository(dialect = Dialect.POSTGRES)
interface BillingBalanceHistoryRepository : CoroutinePageableCrudRepository<BillingBalanceHistory, Long> {
    suspend fun existsByIdempotencyKey(idempotencyKey: String): Boolean
    suspend fun findByIdempotencyKey(idempotencyKey: String): BillingBalanceHistory?

    @Query("SELECT * FROM billing_balance_history WHERE idempotency_key = :idempotencyKey FOR UPDATE")
    suspend fun findByIdempotencyKeyForUpdate(idempotencyKey: String): BillingBalanceHistory?

    suspend fun findByBillingAccountIdAndSourceRefOrderByCreatedAtDesc(
        billingAccountId: Long,
        sourceRef: String,
        pageable: Pageable,
    ): Page<BillingBalanceHistory>

    suspend fun findByReversesHistoryId(reversesHistoryId: Long): BillingBalanceHistory?

    suspend fun findByBillingAccountIdOrderByCreatedAtAsc(billingAccountId: Long): List<BillingBalanceHistory>

    suspend fun findByBillingAccountIdInAndSourceTypeIn(
        billingAccountIds: Collection<Long>,
        sourceTypes: Collection<BalanceSourceType>,
        pageable: Pageable,
    ): Page<BillingBalanceHistory>

    suspend fun findByBillingAccountIdOrderByCreatedAtDesc(
        billingAccountId: Long,
        pageable: Pageable,
    ): Page<BillingBalanceHistory>
}
