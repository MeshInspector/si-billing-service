package io.smileinspector.billingservice.repository

import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.billingservice.entity.ChargebeePriceMapping

@JdbcRepository(dialect = Dialect.POSTGRES)
interface ChargebeePriceMappingRepository : CoroutinePageableCrudRepository<ChargebeePriceMapping, Long> {
    suspend fun findByChargebeeItemPriceIdAndIsActiveTrue(chargebeeItemPriceId: String): ChargebeePriceMapping?

    suspend fun findByInternalProductCodeAndIsActiveTrue(internalProductCode: String): ChargebeePriceMapping?

    suspend fun findByInternalProductCodeInAndIsActiveTrueOrderByInternalProductCode(
        internalProductCodes: Collection<String>,
    ): List<ChargebeePriceMapping>

    suspend fun findByInternalProductCode(internalProductCode: String): List<ChargebeePriceMapping>
}
