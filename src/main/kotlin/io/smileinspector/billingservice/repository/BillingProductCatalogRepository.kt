package io.smileinspector.billingservice.repository

import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.ProductType

@JdbcRepository(dialect = Dialect.POSTGRES)
interface BillingProductCatalogRepository : CoroutinePageableCrudRepository<BillingProductCatalog, String> {
    suspend fun findByCode(code: String): BillingProductCatalog?

    suspend fun findByProductTypeInAndIsActiveTrueOrderByCode(
        productTypes: Collection<ProductType>,
    ): List<BillingProductCatalog>
}
