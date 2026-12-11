package io.smileinspector.billingservice.repository

import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.billingservice.entity.BillingPlanHistory

@JdbcRepository(dialect = Dialect.POSTGRES)
interface BillingPlanHistoryRepository : CoroutinePageableCrudRepository<BillingPlanHistory, Long> {
    suspend fun existsByChargebeeEventId(chargebeeEventId: String): Boolean
    suspend fun findByIdempotencyKey(idempotencyKey: String): BillingPlanHistory?
}
