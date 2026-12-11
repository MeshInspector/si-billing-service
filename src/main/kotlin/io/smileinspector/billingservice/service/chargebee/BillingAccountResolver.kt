package io.smileinspector.billingservice.service.chargebee

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.LocalManagedPlans
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.OperationType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.util.ChargebeePassThru
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.util.UUID

private val logger = KotlinLogging.logger {}

private const val DEFAULT_PLAN_CODE = LocalManagedPlans.PAY_AS_YOU_GO

@Singleton
open class BillingAccountResolver(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val billingProductCatalogRepository: BillingProductCatalogRepository,
    private val chargebeePassThru: ChargebeePassThru,
) {
    @Transactional
    open suspend fun findOrCreateWithDefaultPlan(accountUid: UUID, initialGrant: Boolean = true): Pair<BillingAccount, Boolean> {
        billingAccountRepository.findByAccountUid(accountUid)?.let { return it to false }
        return createWithDefaultPlan(accountUid, initialGrant)
    }

    @Transactional
    open suspend fun createWithDefaultPlan(accountUid: UUID, initialGrant: Boolean = true): Pair<BillingAccount, Boolean> {
        val defaultPlanProduct = billingProductCatalogRepository.findByCode(DEFAULT_PLAN_CODE)
            ?: error("Default plan product not found in catalog: code=$DEFAULT_PLAN_CODE")
        val initialBalance = if (initialGrant) defaultPlanProduct.creditsAmount else BigDecimal.ZERO

        val rowsInserted = billingAccountRepository.insertIfAbsent(
            accountUid = accountUid,
            initialBalance = initialBalance,
            accessStatus = AccessStatus.ACTIVE.name,
            planCode = defaultPlanProduct.code,
            planStatus = BillingPlanStatus.ACTIVE.name,
        )
        val billingAccount = billingAccountRepository.findByAccountUid(accountUid)
            ?: error("billing_account inserted but not found on re-select: accountUid=$accountUid")

        val created = rowsInserted == 1
        if (created) {
            logger.info {
                "billing_account.created_with_default_plan: accountUid=$accountUid, planCode=$DEFAULT_PLAN_CODE, credits=$initialBalance"
            }
        }
        if (created && initialGrant) {
            billingBalanceHistoryRepository.save(
                BillingBalanceHistory(
                    billingAccountId = billingAccount.id!!,
                    operationType = OperationType.PAY_AS_YOU_GO_GRANT,
                    amountDelta = defaultPlanProduct.creditsAmount,
                    balanceBefore = BigDecimal.ZERO,
                    balanceAfter = defaultPlanProduct.creditsAmount,
                    sourceType = BalanceSourceType.PAY_AS_YOU_GO,
                    productCode = defaultPlanProduct.code,
                    reason = "Initial pay-as-you-go plan grant",
                )
            )
        }
        return billingAccount to created
    }

    open suspend fun findOrCreate(
        customerId: String,
        passThruContent: String?,
        eventType: String,
        eventId: String
    ): BillingAccount? {
        billingAccountRepository.findByChargebeeCustomerId(customerId)?.let { return it }
        val accountUid = parseAsUuid(customerId)
            ?: chargebeePassThru.parseAccountUid(passThruContent)
        if (accountUid == null) {
            logger.warn {
                "billing_account.find_or_create: no account for chargebee_customer_id=$customerId " +
                    "and no accountUid derivable event_type=$eventType event=$eventId"
            }
            return null
        }
        val billingAccount = billingAccountRepository.findByAccountUid(accountUid)
        if (billingAccount != null) {
            logger.info {
                "billing_account.find_or_create: linking existing accountUid=$accountUid to " +
                    "chargebee_customer_id=$customerId event_type=$eventType event=$eventId"
            }
            return billingAccountRepository.update(billingAccount.copy(chargebeeCustomerId = customerId))
        }
        logger.info {
            "billing_account.find_or_create: creating new billing_account accountUid=$accountUid " +
                "chargebee_customer_id=$customerId event_type=$eventType event=$eventId"
        }
        return billingAccountRepository.save(
            BillingAccount(
                accountUid = accountUid,
                chargebeeCustomerId = customerId
            )
        )
    }

    private fun parseAsUuid(value: String): UUID? =
        runCatching { UUID.fromString(value) }.getOrNull()
}
