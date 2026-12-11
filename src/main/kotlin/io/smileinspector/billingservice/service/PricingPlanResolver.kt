package io.smileinspector.billingservice.service

import io.smileinspector.billingservice.repository.ChargebeePriceMappingRepository
import jakarta.inject.Singleton

data class ResolvedChargebeePrice(
    val itemPriceId: String,
    val currencyCode: String
)

@Singleton
class PricingPlanResolver(
    private val chargebeePriceMappingRepository: ChargebeePriceMappingRepository
) {

    suspend fun resolve(planCode: String): ResolvedChargebeePrice {
        val chargebeePriceMapping = chargebeePriceMappingRepository.findByInternalProductCodeAndIsActiveTrue(planCode)
            ?: throw IllegalArgumentException("Unknown or inactive planCode: $planCode")
        return ResolvedChargebeePrice(
            itemPriceId = chargebeePriceMapping.chargebeeItemPriceId,
            currencyCode = chargebeePriceMapping.currencyCode
        )
    }
}