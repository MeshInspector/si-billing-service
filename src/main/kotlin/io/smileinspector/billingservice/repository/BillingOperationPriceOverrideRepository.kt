package io.smileinspector.billingservice.repository

import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.billingservice.entity.BillingOperationPriceOverride

@JdbcRepository(dialect = Dialect.POSTGRES)
interface BillingOperationPriceOverrideRepository : CoroutinePageableCrudRepository<BillingOperationPriceOverride, Long> {
    suspend fun findByBillingAccountIdAndOperationCode(
        billingAccountId: Long,
        operationCode: String
    ): BillingOperationPriceOverride?

    suspend fun findByBillingAccountId(billingAccountId: Long): List<BillingOperationPriceOverride>

    suspend fun deleteByBillingAccountIdAndOperationCode(billingAccountId: Long, operationCode: String): Int
}
