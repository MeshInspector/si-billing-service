package io.smileinspector.billingservice.service

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.OperationPriceItem
import io.smileinspector.billingservice.dto.OperationPriceListResponse
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingOperationPriceOverride
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingOperationCatalogRepository
import io.smileinspector.billingservice.repository.BillingOperationPriceOverrideRepository
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.util.UUID

private val logger = KotlinLogging.logger {}

@Singleton
open class OperationPriceService(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingOperationCatalogRepository: BillingOperationCatalogRepository,
    private val billingOperationPriceOverrideRepository: BillingOperationPriceOverrideRepository,
) {

    @Transactional(readOnly = true)
    open suspend fun list(accountUid: UUID): OperationPriceListResponse {
        val billingAccount = billingAccountRepository.findByAccountUid(accountUid)
        val overrides = billingAccount
            ?.let { billingOperationPriceOverrideRepository.findByBillingAccountId(it.id!!) }
            .orEmpty()
            .associate { it.operationCode to it.creditsCost }
        val items = billingOperationCatalogRepository.findByIsActiveTrueOrderByOperationCode().map {
            val override = overrides[it.operationCode]
            OperationPriceItem(
                operationCode = it.operationCode,
                name = it.name,
                defaultCreditsCost = it.defaultCreditsCost,
                overrideCreditsCost = override,
                effectiveCreditsCost = override ?: it.defaultCreditsCost,
            )
        }
        return OperationPriceListResponse(accountUid = accountUid, items = items)
    }

    @Transactional
    open suspend fun setOverride(accountUid: UUID, operationCode: String, creditsCost: BigDecimal): OperationPriceListResponse {
        val billingAccount = findBillingAccount(accountUid)
        billingOperationCatalogRepository.findByOperationCodeAndIsActiveTrue(operationCode)
            ?: throw ObjectNotFoundException("Operation not found or inactive: operationCode=$operationCode")

        val existing = billingOperationPriceOverrideRepository
            .findByBillingAccountIdAndOperationCode(billingAccount.id!!, operationCode)
        if (existing == null) {
            billingOperationPriceOverrideRepository.save(
                BillingOperationPriceOverride(
                    billingAccountId = billingAccount.id,
                    operationCode = operationCode,
                    creditsCost = creditsCost,
                )
            )
        } else {
            billingOperationPriceOverrideRepository.update(existing.copy(creditsCost = creditsCost))
        }

        logger.info { "Set operation price override: accountUid=$accountUid, operationCode=$operationCode, creditsCost=$creditsCost" }
        return list(accountUid)
    }

    @Transactional
    open suspend fun removeOverride(accountUid: UUID, operationCode: String): OperationPriceListResponse {
        val billingAccount = findBillingAccount(accountUid)
        billingOperationPriceOverrideRepository.deleteByBillingAccountIdAndOperationCode(billingAccount.id!!, operationCode)

        logger.info { "Removed operation price override: accountUid=$accountUid, operationCode=$operationCode" }
        return list(accountUid)
    }

    private suspend fun findBillingAccount(accountUid: UUID): BillingAccount =
        billingAccountRepository.findByAccountUid(accountUid)
            ?: throw ObjectNotFoundException("Billing account not found: accountUid=$accountUid")
}
