package io.smileinspector.billingservice.repository

import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.billingservice.entity.BillingOperationCatalog

@JdbcRepository(dialect = Dialect.POSTGRES)
interface BillingOperationCatalogRepository : CoroutinePageableCrudRepository<BillingOperationCatalog, String> {
    suspend fun findByOperationCodeAndIsActiveTrue(operationCode: String): BillingOperationCatalog?
    suspend fun findByIsActiveTrueOrderByOperationCode(): List<BillingOperationCatalog>
}
