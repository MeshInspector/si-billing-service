package io.smileinspector.billingservice.service

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.BillingProductItem
import io.smileinspector.billingservice.dto.BillingProductListResponse
import io.smileinspector.billingservice.dto.ChargebeePriceMappingItem
import io.smileinspector.billingservice.dto.CreateBillingProductRequest
import io.smileinspector.billingservice.dto.PlanCodeItem
import io.smileinspector.billingservice.dto.PlanCodeListResponse
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.ChargebeePriceMapping
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.ChargebeePriceMappingRepository
import jakarta.inject.Singleton

private val logger = KotlinLogging.logger {}

@Singleton
open class BillingProductCatalogService(
    private val billingProductCatalogRepository: BillingProductCatalogRepository,
    private val chargebeePriceMappingRepository: ChargebeePriceMappingRepository,
) {

    @Transactional(readOnly = true)
    open suspend fun listAdminManagedPlans(): PlanCodeListResponse {
        val items = billingProductCatalogRepository
            .findByProductTypeInAndIsActiveTrueOrderByCode(ProductType.ADMIN_MANAGED)
            .map { PlanCodeItem(it.code, it.name, it.productType, it.creditsAmount) }
        return PlanCodeListResponse(items = items, totalCount = items.size.toLong())
    }

    @Transactional(readOnly = true)
    open suspend fun list(): BillingProductListResponse {
        val catalogProducts = billingProductCatalogRepository
            .findByProductTypeInAndIsActiveTrueOrderByCode(ProductType.PURCHASABLE)
        if (catalogProducts.isEmpty()) {
            return BillingProductListResponse(plans = emptyList(), topups = emptyList())
        }
        val productCodes = catalogProducts.map { it.code }
        val mappingsByCode = chargebeePriceMappingRepository
            .findByInternalProductCodeInAndIsActiveTrueOrderByInternalProductCode(productCodes)
            .groupBy { it.internalProductCode }
        val items = catalogProducts.map { it.toItem(mappingsByCode[it.code].orEmpty()) }
        return BillingProductListResponse(
            plans = items.filter { it.productType == ProductType.SUBSCRIPTION },
            topups = items.filter { it.productType == ProductType.ONE_TIME },
        )
    }

    @Transactional
    open suspend fun create(request: CreateBillingProductRequest): BillingProductItem {
        if (request.productType !in ProductType.PURCHASABLE) {
            throw IllegalArgumentException(
                "productType must be one of ${ProductType.PURCHASABLE} (admin-managed types are seeded only): " +
                    "productType=${request.productType}"
            )
        }
        if (billingProductCatalogRepository.findByCode(request.code) != null) {
            throw IllegalArgumentException("Product already exists: code=${request.code}")
        }

        val product = billingProductCatalogRepository.save(
            BillingProductCatalog(
                code = request.code,
                name = request.name,
                creditsAmount = request.creditsAmount,
                productType = request.productType,
                isActive = true,
            )
        )

        val savedMappings = request.mappings.map { mapping ->
            chargebeePriceMappingRepository.save(
                ChargebeePriceMapping(
                    chargebeeItemPriceId = mapping.chargebeeItemPriceId,
                    internalProductCode = product.code,
                    grantTrigger = mapping.grantTrigger,
                    currencyCode = mapping.currencyCode,
                    isActive = true,
                )
            )
        }

        logger.info {
            "Created billing product: code=${product.code}, productType=${product.productType}, " +
                "mappings=${savedMappings.size}"
        }
        return product.toItem(savedMappings)
    }

    @Transactional
    open suspend fun softDelete(code: String) {
        val catalogProduct = billingProductCatalogRepository.findByCode(code)
            ?: throw ObjectNotFoundException("Product not found: code=$code")

        if (catalogProduct.isActive) {
            billingProductCatalogRepository.update(catalogProduct.copy(isActive = false))
        }
        chargebeePriceMappingRepository
            .findByInternalProductCode(code)
            .filter { it.isActive }
            .forEach { mapping ->
                chargebeePriceMappingRepository.update(mapping.copy(isActive = false))
            }

        logger.info { "Soft-deleted billing product: code=$code" }
    }

    private fun BillingProductCatalog.toItem(mappings: List<ChargebeePriceMapping>) =
        BillingProductItem(
            code = code,
            name = name,
            creditsAmount = creditsAmount,
            productType = productType,
            mappings = mappings.map {
                ChargebeePriceMappingItem(
                    chargebeeItemPriceId = it.chargebeeItemPriceId,
                    currencyCode = it.currencyCode,
                    grantTrigger = it.grantTrigger,
                )
            },
        )
}
