package io.smileinspector.billingservice.repository

import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.billingservice.entity.BillingSubscription

@JdbcRepository(dialect = Dialect.POSTGRES)
interface BillingSubscriptionRepository : CoroutinePageableCrudRepository<BillingSubscription, Long> {
    suspend fun findByChargebeeSubscriptionId(chargebeeSubscriptionId: String): BillingSubscription?

    suspend fun findFirstByBillingAccountIdAndCancelledAtIsNullOrderByCurrentTermEndDesc(
        billingAccountId: Long,
    ): BillingSubscription?

    suspend fun findAllByBillingAccountIdAndCancelledAtIsNull(
        billingAccountId: Long,
    ): List<BillingSubscription>

    suspend fun existsByBillingAccountIdAndIdNotAndCancelledAtIsNull(
        billingAccountId: Long,
        id: Long,
    ): Boolean
}
